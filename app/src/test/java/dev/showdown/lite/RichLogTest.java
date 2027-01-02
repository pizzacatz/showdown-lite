package dev.showdown.lite;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class RichLogTest {
    /** Each tag of the message this line makes, as "text@the word it is put after". */
    private static List<String> tags(String line) throws Exception {
        String[] start = BattleFlowTest.upTo("|turn|1"), l = Arrays.copyOf(start, start.length + 1);
        l[start.length] = line;
        Battle b = new Battle(BattleFlowTest.ROOM);
        b.myName = "Alder";
        RichLog r = new RichLog();
        r.history = new ArrayList<>();
        r.begin(b);
        b.tap = r;
        List<String> text = new ArrayList<>();
        b.feed(l, 0, (t, k) -> { }, text);
        List<String> out = new ArrayList<>();
        RichLog.Note[] notes = r.notes(text.size());
        for (RichLog.Tag t : notes[notes.length - 1].tags) out.add(t.text + "@" + t.anchor);
        return out;
    }

    @Test public void aStatChangeIsMarkedAfterTheWordShowdownUses() throws Exception {
        assertEquals(Arrays.asList("▲@rose", "now +1@rose"), tags("|-boost|p1a: Incineroar|def|1"));
        assertEquals(Arrays.asList("▼@fell", "now −1@fell"), tags("|-unboost|p1a: Incineroar|def|1"));
    }

    @Test public void aStatChangeFromAnItemIsWordedTheOtherWay() throws Exception {
        assertEquals(Arrays.asList("▲▲@raised", "now +2@raised"), tags("|-boost|p1a: Incineroar|def|2|[from] item: Mirror Herb"));
        assertEquals(Arrays.asList("▼@lowered", "now −1@lowered"), tags("|-unboost|p1a: Incineroar|spe|1|[from] item: Room Service"));
    }
}
