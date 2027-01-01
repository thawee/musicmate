package apincer.music.room;

import static org.junit.Assert.assertEquals;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;
import java.util.TreeMap;

import apincer.music.core.Constants;
import apincer.music.core.model.SearchCriteria;
import apincer.music.core.model.Track;
import apincer.music.room.entity.TrackEntity;

/** The artist cards, the list each one opens and the header count must agree. */
@RunWith(AndroidJUnit4.class)
public class ArtistListTest {
    private MusicRoomDatabase room;
    private RoomDbHelper helper;

    @Before
    public void open() {
        room = Room.inMemoryDatabaseBuilder(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                MusicRoomDatabase.class).build();
        helper = new RoomDbHelper(room);
    }

    @After
    public void close() {
        room.close();
    }

    @Test
    public void everyArtistCardOpensAsManyTracksAsItAndTheHeaderSay() {
        insert(1, "Same title", "Kasem Quartet");
        insert(2, "Same title", "Kasem Quartet");
        insert(3, "Duet", "Kasem Quartet, The Lanterns");
        insert(4, "No artist", "");
        insert(5, "Null artist", null);
        insert(6, "Blank artist", "  ");
        insert(7, "Tagged unknown", "Unknown Artist");

        Map<String, Long> cards = new TreeMap<>();
        for (Track card : helper.getArtistWithStats()) cards.put(card.getTitle(), card.getChildCount());

        assertEquals(Map.of("Kasem Quartet", 3L, "The Lanterns", 1L, "Unknown Artist", 4L), cards);
        for (Map.Entry<String, Long> card : cards.entrySet()) {
            assertEquals(card.getKey(), (long) card.getValue(), helper.findByArtist(card.getKey(), 0, 0).size());
            SearchCriteria opened = new SearchCriteria(SearchCriteria.TYPE.ARTIST);
            opened.setKeyword(card.getKey());
            assertEquals(card.getKey(), (long) card.getValue(), helper.getSearchStats(opened).getTotalCount());
            SearchCriteria filtered = new SearchCriteria(SearchCriteria.TYPE.LIBRARY);
            filtered.setFilterType(Constants.FILTER_TYPE_ARTIST);
            filtered.setFilterText(card.getKey());
            assertEquals(card.getKey(), (long) card.getValue(), helper.getSearchStats(filtered).getTotalCount());
        }
    }

    @Test
    public void genreCountIncludesSongsWithTheSameTitle() {
        insert(1, "Same title", "Kasem Quartet");
        insert(2, "Same title", "Kasem Quartet");

        SearchCriteria genre = new SearchCriteria(SearchCriteria.TYPE.GENRE);
        genre.setKeyword("Classical");
        assertEquals(2, helper.getSearchStats(genre).getTotalCount());
    }

    private void insert(long id, String title, String artist) {
        TrackEntity entity = new TrackEntity();
        entity.setId(id);
        entity.setUniqueKey("key-" + id);
        entity.setPath("/m/" + id + ".flac");
        entity.setTitle(title);
        entity.setArtist(artist);
        entity.setGenre("Classical");
        room.trackDao().insert(entity);
    }
}
