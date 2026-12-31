package dev.showdown.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class HistoryFilterTest {
    private final FakePrefs p = new FakePrefs();
    private final List<History.E> all = new ArrayList<>(); // newest first
    private final HistoryFilter f = new HistoryFilter();

    private void add(String opp, char result, String format, int daysAgo, int turns, String team) {
        History.E e = new History.E();
        e.opp = opp; e.result = result; e.format = format; e.turns = turns; e.teamId = team;
        e.formatName = format;
        e.theirs = "Urshifu-Rapid-Strike,Torkoal";
        e.time = System.currentTimeMillis() - daysAgo * 86_400_000L - 1000;
        all.add(e);
    }

    @Before public void start() {
        add("Jin Oj", 'W', "a", 0, 9, "t1");
        add("jinojo", 'L', "a", 1, 5, "t1");
        add("jinoj", 'L', "a", 2, 0, "t2");
        add("Mossy", 'T', "a", 8, 12, "t2");
        add("JINOJ", 'W', "b", 40, 7, "t1");
    }

    @Test public void aPlayerIsMatchedByIdNotByPartOfTheName() {
        f.player = "jinoj";
        assertEquals(Arrays.asList(0, 2, 4), f.counted(p, all));
        assertArrayEquals(new int[]{2, 1, 0}, HistoryFilter.record(all, f.counted(p, all), 99));
        f.format = "a";
        assertEquals(Arrays.asList(0, 2), f.counted(p, all));
    }

    @Test public void theRecordLeavesOutWonAndLost() {
        f.player = "jinoj";
        f.result = 1;
        List<Integer> c = f.counted(p, all);
        assertArrayEquals(new int[]{2, 1, 0}, HistoryFilter.record(all, c, 99));
        assertEquals(Arrays.asList(0, 4), f.listed(all, c));
        f.result = 3; // losses with no reason given
        assertEquals(Arrays.asList(2), f.listed(all, c));
    }

    @Test public void teamPeriodAndSearchNarrowTogether() {
        f.team = "t1";
        assertEquals(Arrays.asList(0, 1, 4), f.counted(p, all));
        f.days = 7;
        assertEquals(Arrays.asList(0, 1), f.counted(p, all));
        f.query = " JINOJO rapid strike ";
        assertEquals(Arrays.asList(1), f.counted(p, all));
        f.query = "pelipper";
        assertEquals(0, f.counted(p, all).size());
    }

    @Test public void orders() {
        List<Integer> c = f.counted(p, all);
        assertEquals(Arrays.asList(0, 1, 2, 3, 4), f.listed(all, c));
        f.order = 1;
        assertEquals(Arrays.asList(4, 3, 2, 1, 0), f.listed(all, c));
        f.order = 2;
        assertEquals(Arrays.asList(3, 0, 4, 1, 2), f.listed(all, c));
        f.order = 3; // the battle whose length isn't known stays last
        assertEquals(Arrays.asList(1, 4, 0, 3, 2), f.listed(all, c));
    }

    @Test public void lastTenAreTheNewest() {
        assertArrayEquals(new int[]{1, 1, 0}, HistoryFilter.record(all, f.counted(p, all), 2));
    }

    @Test public void playersMostPlayedFirst() {
        List<HistoryFilter.Foe> l = new ArrayList<>(HistoryFilter.foes(all, "").values());
        assertEquals("Jin Oj", l.get(0).name);
        assertEquals("2–1", l.get(0).record());
        assertEquals("jinojo", l.get(1).name);
        assertEquals("0–0–1", l.get(2).record());
        assertEquals(2, HistoryFilter.foes(all, "a").get("jinoj").games());
    }
}
