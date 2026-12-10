package apincer.music.core.codec;

import static apincer.music.core.Constants.MEDIA_ENC_AIFF;
import static apincer.music.core.Constants.MEDIA_ENC_DFF;
import static apincer.music.core.Constants.MEDIA_ENC_DSF;
import static apincer.music.core.Constants.MEDIA_ENC_ALAC;
import static apincer.music.core.Constants.MEDIA_ENC_FLAC;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import com.antonkarpenko.ffmpegkit.FFmpegKit;
import com.antonkarpenko.ffmpegkit.FFmpegSession;
import com.antonkarpenko.ffmpegkit.ReturnCode;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Locale;

import apincer.music.core.model.Track;
import apincer.music.core.utils.StringUtils;
import io.nayuki.flac.common.StreamInfo;
import io.nayuki.flac.decode.FlacDecoder;

public class AudioDecoder {
    private static final String TAG = "AudioDecoder";
    /** DSD has no PCM samples of its own; it is analyzed as this PCM format. */
    public static final int DSD_PCM_RATE = 88200;
    public static final int DSD_PCM_BITS = 24;

    /**
     * Decode audio file to PCM bytes using JCodec
     *
     * @param tag           Path to audio file
     * @param maxDurationSeconds Maximum duration to decode in seconds
     * @return PCM audio bytes
     * @throws IOException if decoding fails
     */
    public static byte[] decodeAudio(Track tag, int maxDurationSeconds) throws IOException {
        String filePath = tag.getPath();
        String enc = StringUtils.toUpperCase(tag.getAudioEncoding());
        try {
            return switch (enc) {
                case MEDIA_ENC_ALAC -> decodeAlac(tag, maxDurationSeconds);
                case MEDIA_ENC_FLAC -> decodeFlac(filePath, maxDurationSeconds);
                case MEDIA_ENC_AIFF -> decodeAiff(filePath, maxDurationSeconds);
                case MEDIA_ENC_DSF, MEDIA_ENC_DFF -> decodeWithFFmpeg(filePath, maxDurationSeconds, "s24le", "-ar " + DSD_PCM_RATE);
                default -> decodeAndroid(filePath, maxDurationSeconds);
            };
        } catch (Exception e) {
            // Log the exception
            android.util.Log.w(TAG, "Failed to decode with specialized decoder for " + enc +
                    ": " + e.getMessage() + ". Falling back to Android decoder.");

            // Fallback to Android decoder
            return decodeAndroid(filePath, maxDurationSeconds);
        }
    }

    public static byte[] decodeAlac(Track tag, int maxDurationSeconds) throws IOException {
        String pcmFormat = switch (tag.getAudioBitsDepth()) {
            case 24 -> "s24le";
            case 32 -> "s32le";
            default -> "s16le";
        };
        return decodeWithFFmpeg(tag.getPath(), maxDurationSeconds, pcmFormat, "");
    }

    /** Decodes the first seconds of a file to raw little-endian PCM in the given format with FFmpeg. */
    private static byte[] decodeWithFFmpeg(String filePath, int maxDurationSeconds, String pcmFormat, String outputOptions) throws IOException {
        File inputFile = new File(filePath);
        if (!inputFile.exists()) {
            throw new IOException("File not found: " + filePath);
        }

        // Unique file in the app cache (java.io.tmpdir): never in the music folder, safe in parallel
        File outputFile = File.createTempFile("decode", ".pcm");

        // -t limits the decoded duration
        String command = String.format(Locale.US, "-y -i %s -t %d %s -f %s -acodec pcm_%s %s",
                FFMpegHelper.input(filePath), maxDurationSeconds, outputOptions, pcmFormat, pcmFormat, FFmpegArgs.quote(outputFile.getAbsolutePath()));

        try {
            FFmpegSession session = FFmpegKit.execute(command);
            if (!ReturnCode.isSuccess(session.getReturnCode())) {
                throw new IOException("FFmpeg decoding failed with return code: " + session.getReturnCode() +
                        " and logs: " + session.getAllLogsAsString());
            }
            try (FileInputStream fis = new FileInputStream(outputFile);
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = fis.read(buffer)) != -1) {
                    baos.write(buffer, 0, bytesRead);
                }
                return baos.toByteArray();
            }
        } finally {
            outputFile.delete();
        }
    }

    public static byte[] decodeAndroid(String audioFile, int durationInSeconds) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(audioFile);

        MediaFormat format = null;
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            format = extractor.getTrackFormat(i);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime!= null && mime.startsWith("audio/")) {
                extractor.selectTrack(i);
                break;
            }
        }

        if (format == null) {
            throw new IOException("No audio track found in file.");
        }

        MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
        codec.configure(format, null, null, 0);
        codec.start();

        int sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int bitPerSample =  getBitsPerSample(format);
        int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        int bufferSize = sampleRate * channels * (bitPerSample / 8) * durationInSeconds;

        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        boolean isEOS = false;

        while (!isEOS) {
            int inIndex = codec.dequeueInputBuffer(10000);
            if (inIndex >= 0) {
                ByteBuffer buffer = codec.getInputBuffer(inIndex);
                if (buffer != null) {
                    int sampleSize = extractor.readSampleData(buffer, 0);
                    if (sampleSize < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        isEOS = true;
                    } else {
                        codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.getSampleTime(), 0);
                        extractor.advance();
                    }
                }
            }

            int outIndex = codec.dequeueOutputBuffer(info, 10000);
            while (outIndex >= 0) {
                ByteBuffer buffer = codec.getOutputBuffer(outIndex);
                if (buffer != null) {
                    byte[] chunk = new byte[info.size];
                    buffer.get(chunk);
                    buffer.clear();
                    byteArrayOutputStream.write(chunk);
                }
                codec.releaseOutputBuffer(outIndex, false);
                outIndex = codec.dequeueOutputBuffer(info, 0);
            }
            if (byteArrayOutputStream.size() > bufferSize) break;
        }

        codec.stop();
        codec.release();
        extractor.release();

        return byteArrayOutputStream.toByteArray();
    }


    public static byte[] decodeFlac(String filePath, int maxDurationSeconds) throws IOException {
        File file = new File(filePath);
        if (!file.exists()) {
            throw new IOException("File not found: " + filePath);
        }

        try (FlacDecoder decoder = new FlacDecoder(file)) {
            // Create a FlacDecoder instance

            // Handle metadata header blocks
            while (decoder.readAndHandleMetadataBlock() != null);

            // Read the stream info to get audio parameters
            StreamInfo streamInfo = decoder.streamInfo;
            if (streamInfo == null) {
                throw new IOException("Failed to read FLAC stream info from file: " + filePath);
            }

            int sampleRate = streamInfo.sampleRate;
            int channels = streamInfo.numChannels;
            int bitsPerSample = streamInfo.sampleDepth;
            int bytesPerSample = (bitsPerSample + 7) / 8;

            // Calculate buffer size based on max duration
            int bufferSize = sampleRate * channels * bytesPerSample * maxDurationSeconds;
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream(bufferSize);

            // Decode audio samples - using 2D array as required by the decoder
            // First dimension: channels, Second dimension: samples
            int[][] samples = new int[channels][65536];  // Buffer for decoded samples
            int totalBytesRead = 0;

            try {
                while (totalBytesRead < bufferSize) {
                    int blockSize = decoder.readAudioBlock(samples, 0);
                    if (blockSize <= 0) break;  // End of stream

                    // Convert samples to bytes and write to output stream
                    // Process each sample across all channels
                    for (int i = 0; i < blockSize; i++) {
                        // Process each channel
                        for (int ch = 0; ch < channels; ch++) {
                            int sample = samples[ch][i];

                            // Write sample as bytes (little-endian)
                            for (int j = 0; j < bytesPerSample; j++) {
                                outputStream.write((sample >> (j * 8)) & 0xFF);
                            }
                        }
                    }

                    totalBytesRead += blockSize * channels * bytesPerSample;
                    if (totalBytesRead >= bufferSize) break;
                }
            } catch (EOFException e) {
                // End of file reached
            }

            return outputStream.toByteArray();
        }
    }


    public static byte[] decodeAiff(String filePath, int maxDurationSeconds) throws IOException {
        try (FileInputStream fis = new FileInputStream(filePath)) {
            // Read AIFF header
            byte[] header = new byte[12];
            if (fis.read(header) != 12) {
                throw new IOException("Invalid AIFF file - too short");
            }

            // Verify "FORM" chunk
            if (!"FORM".equals(new String(header, 0, 4))) {
                throw new IOException("Not an AIFF file - missing FORM chunk");
            }

            // Verify "AIFF" format
            if (!"AIFF".equals(new String(header, 8, 4))) {
                throw new IOException("Not an AIFF file - missing AIFF identifier");
            }

            // Find and process chunks
            int sampleRate = 0;
            int channels = 0;
            int bitDepth = 0;
            long dataOffset = 0;
            int dataSize = 0;

            // Read chunks until we find COMM and SSND
            byte[] chunkHeader = new byte[8];
            while (fis.read(chunkHeader) == 8) {
                String chunkId = new String(chunkHeader, 0, 4);
                int chunkSize = ((chunkHeader[4] & 0xFF) << 24) |
                        ((chunkHeader[5] & 0xFF) << 16) |
                        ((chunkHeader[6] & 0xFF) << 8) |
                        (chunkHeader[7] & 0xFF);

                if ("COMM".equals(chunkId)) {
                    // Parse COMM chunk for format info
                    byte[] commData = new byte[chunkSize];
                    if (fis.read(commData) != chunkSize) {
                        throw new IOException("Incomplete COMM chunk");
                    }

                    channels = ((commData[0] & 0xFF) << 8) | (commData[1] & 0xFF);
                    bitDepth = ((commData[6] & 0xFF) << 8) | (commData[7] & 0xFF);

                    // Parse 80-bit IEEE 754 extended precision float for sample rate
                    sampleRate = parseExtended(commData, 8);
                }
                else if ("SSND".equals(chunkId)) {
                    // Found sound data
                    dataOffset = fis.getChannel().position();
                    dataSize = chunkSize;

                    // Skip offset and blockSize fields (8 bytes)
                    fis.skip(8);
                    dataOffset += 8;
                    dataSize -= 8;

                    // Break as we now have everything we need
                    break;
                }
                else {
                    // Skip unknown chunk
                    fis.skip(chunkSize);
                }
            }

            if (sampleRate == 0 || channels == 0 || bitDepth == 0 || dataOffset == 0) {
                throw new IOException("Missing required AIFF chunks");
            }

            // Calculate how much data to read
            int bytesPerSample = bitDepth / 8;
            int bytesPerSecond = sampleRate * channels * bytesPerSample;
            int bytesToRead = Math.min(dataSize, bytesPerSecond * maxDurationSeconds);

            // Read PCM data
            fis.getChannel().position(dataOffset);
            byte[] audioData = new byte[bytesToRead];
            int bytesRead = fis.read(audioData);

            // Convert from big-endian (AIFF) to little-endian (PCM) if needed
            if (bytesPerSample > 1) {
                for (int i = 0; i < bytesRead; i += bytesPerSample) {
                    for (int j = 0; j < bytesPerSample / 2; j++) {
                        byte temp = audioData[i + j];
                        audioData[i + j] = audioData[i + bytesPerSample - 1 - j];
                        audioData[i + bytesPerSample - 1 - j] = temp;
                    }
                }
            }

            return audioData;
        }
    }

    public static int getBitsPerSample(MediaFormat format) {
        try {
            return format.getInteger("bits-per-sample");
        }catch (Exception ex) {
            int pcmEncoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT);
            return switch (pcmEncoding) {
                case android.media.AudioFormat.ENCODING_PCM_8BIT -> 8;
                case android.media.AudioFormat.ENCODING_PCM_16BIT -> 16;
                case android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32; // Float typically uses 32 bits
                case android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24;
                case android.media.AudioFormat.ENCODING_PCM_32BIT -> 32;
                default -> 16;
            };
        }
    }

    private static int parseExtended(byte[] bytes, int offset) {
        int exponent = ((bytes[offset] & 0x7F) << 8) | (bytes[offset + 1] & 0xFF);
        long mantissa = 0;
        for (int i = 0; i < 8; i++) {
            mantissa = (mantissa << 8) | (bytes[offset + 2 + i] & 0xFF);
        }
        if (exponent == 0 && mantissa == 0) return 0;
        double mantissaDouble = (mantissa < 0) ? (mantissa + 0x1p64) : (double) mantissa;
        double value = (mantissaDouble / 9223372036854775808.0) * Math.pow(2, exponent - 16383);
        return (int) Math.round(value);
    }
}
