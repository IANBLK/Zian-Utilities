package com.zianblk.zianutilities.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class WeightedListTest {
    @Test void percentOfTheTotal() {
        assertEquals(25.0, WeightedList.percent(10, 40), 1e-9);
        assertEquals(100.0, WeightedList.percent(5, 5), 1e-9);
    }

    @Test void percentIsZeroWithoutTotalOrWeight() {
        assertEquals(0, WeightedList.percent(10, 0));
        assertEquals(0, WeightedList.percent(0, 10));
        assertEquals(0, WeightedList.percent(-3, 10));
    }

    @Test void inactiveRowsNeverComeUpAndDoNotCount() {
        var list = new WeightedList<String>(true, List.of(
            new WeightedList.Row<>("t", 10, true, 0, 0, "on"),
            new WeightedList.Row<>("t", 90, false, 0, 0, "off")));
        for (long seed = 0; seed < 50; seed++) assertEquals("on", list.draw(seed));
        assertEquals(100.0, WeightedList.percent(10, 10), 1e-9);
        assertNull(new WeightedList<String>(true, List.of(new WeightedList.Row<>("t", 10, false, 0, 0, "off"))).draw(1));
    }
}
