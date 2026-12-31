package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class ReportStepsTest {
    private final ReportSteps s = new ReportSteps();

    private static ReportSteps.View view(int tab, String vs) {
        ReportSteps.View v = new ReportSteps.View();
        v.tab = tab;
        v.vs = vs;
        return v;
    }

    @Test public void backUndoesOneTapAtATime() {
        ReportSteps.View summary = view(0, ""), foes = view(2, ""), one = view(2, "Amoonguss");
        s.move(summary, foes);
        s.move(foes, one);
        assertSame(foes, s.back(one));
        assertSame(summary, s.back(foes));
        assertNull(s.back(summary));
    }

    @Test public void tabsDoNotPileUp() {
        for (int i = 0; i < 5; i++) { s.move(view(0, ""), view(1, "")); s.move(view(1, ""), view(0, "")); }
        assertNull(s.back(view(0, "")));
    }

    @Test public void takingAFilterOffByHandIsTheSameAsBack() {
        s.move(view(0, ""), view(2, ""));
        s.move(view(2, ""), view(2, "Amoonguss"));
        s.move(view(2, "Amoonguss"), view(2, ""));
        assertEquals(0, s.back(view(2, "")).tab);
    }

    @Test public void theOrderOfAListIsNoStep() {
        ReportSteps.View a = view(2, ""), b = view(2, "");
        b.toughest = true;
        s.move(a, b);
        assertNull(s.back(b));
    }
}
