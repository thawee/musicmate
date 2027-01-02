package apincer.music.core.provider;

import android.net.Uri;
import android.util.Log;

import apincer.music.core.codec.FFmpegArgs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Works on file paths directly; needs all-files access for files outside the app's own directories. */
public class PathMusicFileAccess implements MusicFileAccess {
    private static final String TAG = "PathMusicFileAccess";

    @Override
    public void edit(File target, FileEditor editor) throws Exception {
        java.util.concurrent.locks.ReentrantLock lock = FileSystem.lockFor(target);
        lock.lock();
        try {
            editor.edit(target);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void writeAtomically(File target, ContentWriter writer) throws IOException {
        java.util.concurrent.locks.ReentrantLock lock = FileSystem.lockFor(target);
        lock.lock();
        try {
            File dir = target.getAbsoluteFile().getParentFile();
            if (dir == null || !dir.isDirectory()) {
                // A vanished album folder must not be recreated just to hold one file
                throw new IOException("Folder does not exist: " + dir);
            }
            // Write beside the destination so the final rename is atomic on its filesystem.
            File replacement = File.createTempFile(".mm-", ".tmp", dir);
            try {
                try (FileOutputStream out = new FileOutputStream(replacement)) {
                    writer.write(out);
                    out.getFD().sync();
                }
                Files.move(replacement.toPath(), target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                replacement.delete();
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void copy(File source, File target) throws IOException {
        if (!source.exists()) throw new IOException("Source file does not exist: " + source);
        if (source.getAbsoluteFile().equals(target.getAbsoluteFile())) return;
        mkdirs(target.getAbsoluteFile().getParentFile());
        try (FileChannel in = new FileInputStream(source).getChannel();
             FileChannel out = new FileOutputStream(target).getChannel()) {
            long size = in.size();
            for (long position = 0; position < size; ) {
                long copied = out.transferFrom(in, position, size - position);
                // The source shrank while copying; stop instead of looping forever
                if (copied <= 0) throw new IOException("Source ended early: " + source);
                position += copied;
            }
        }
    }

    @Override
    public boolean move(File source, File target, boolean replaceExisting) {
        if (!source.exists()) return false;
        mkdirs(target.getAbsoluteFile().getParentFile());
        try {
            // The same file: nothing to do, unless only the letter case changes (case-insensitive storage)
            boolean sameFile = target.exists() && Files.isSameFile(source.toPath(), target.toPath());
            if (sameFile && source.getName().equals(target.getName())) return true;
            try {
                if (replaceExisting || sameFile) {
                    Files.move(source.toPath(), target.toPath(),
                            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } else {
                    if (target.exists()) return false;
                    Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
                }
            } catch (AtomicMoveNotSupportedException e) {
                // Another file system (app cache to shared storage): a plain move would copy straight
                // onto the final name, so a crash could leave it truncated. Copy beside it, then rename.
                long lastModified = source.lastModified();
                writeAtomically(target, out -> Files.copy(source.toPath(), out));
                target.setLastModified(lastModified); // a move keeps the file's date
                Files.delete(source.toPath());
            }
            return true;
        } catch (IOException e) {
            Log.e(TAG, "move " + source + " -> " + target, e);
            return false;
        }
    }

    @Override
    public boolean delete(File file) {
        if (!file.exists()) return false;
        try {
            Files.deleteIfExists(file.toPath());
            return true;
        } catch (IOException e) {
            Log.e(TAG, "delete " + file, e);
            return false;
        }
    }

    @Override
    public boolean mkdirs(File dir) {
        return dir == null || dir.isDirectory() || dir.mkdirs() || dir.isDirectory();
    }

    @Override
    public FileChannel openRead(File file) throws IOException {
        return new RandomAccessFile(file, "r").getChannel();
    }

    @Override
    public Uri readUri(File file) {
        return null;
    }

    @Override
    public String ffmpegInput(File file) {
        return FFmpegArgs.quote(file.getPath());
    }

    @Override
    public List<File> list(File dir) {
        File[] children = dir.listFiles();
        return children == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(children));
    }

    @Override
    public List<File> walk(File dir, Predicate<String> nameFilter) throws IOException {
        try (Stream<Path> found = Files.find(dir.toPath(), Integer.MAX_VALUE,
                (path, attributes) -> attributes.isRegularFile() && nameFilter.test(path.getFileName().toString()))) {
            List<File> files = new ArrayList<>();
            found.forEach(path -> files.add(path.toFile()));
            return files;
        }
    }
}
