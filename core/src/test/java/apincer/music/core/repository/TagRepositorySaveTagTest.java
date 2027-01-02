package apincer.music.core.repository;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

import apincer.music.core.model.AudioTag;
import apincer.music.core.model.Track;
import apincer.music.core.repository.spi.DbHelper;

public class TagRepositorySaveTagTest {

    @Test
    public void saveTag_existingId_preservesDrAndMqaAnalysisFields() {
        AudioTag existing = new AudioTag();
        existing.setId(7L);
        existing.setPath("/music/track.flac");
        existing.setUniqueKey("/music/track.flac_0");
        existing.setDynamicRange(12);
        existing.setDrScore(12);
        existing.setMqaSampleRate(192000);
        existing.setQualityInd("MQA Studio");

        AtomicReference<Track> saved = new AtomicReference<>();
        DbHelper db = (DbHelper) Proxy.newProxyInstance(
                DbHelper.class.getClassLoader(),
                new Class<?>[]{DbHelper.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "findById":
                            return existing;
                        case "save":
                            saved.set((Track) args[0]);
                            return null;
                        default:
                            return null;
                    }
                });

        TagRepository repository = new TagRepository(null, db);
        AudioTag basicReread = new AudioTag();
        basicReread.setId(7L);
        basicReread.setPath("/music/track.flac");
        basicReread.setUniqueKey("/music/track.flac_0");
        basicReread.setDynamicRange(0);
        basicReread.setDrScore(0);
        basicReread.setMqaSampleRate(0);
        basicReread.setQualityInd("CD");

        repository.saveTag(basicReread);

        assertEquals(12.0, saved.get().getDynamicRange(), 0.001);
        assertEquals(12.0, saved.get().getDrScore(), 0.001);
        assertEquals(192000, saved.get().getMqaSampleRate());
        assertEquals("MQA Studio", saved.get().getQualityInd());
    }
}
