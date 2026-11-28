package de.vptr.aimathtutor.component.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins ChartUtil's exact SVG. The expected files were generated from the code before the #316 refactor split the charts
 * into helpers, so they show that the refactor kept the output byte for byte. Ordered maps keep the input order fixed.
 * The donut's coordinates truncate {@code Math.cos}/{@code Math.sin} results, which the JDK allows to differ by one ulp
 * between platforms; a coordinate off by one on another platform would come from there, not from a change in the code.
 */
class ChartUtilOutputTest {

    private static String expected(final String file) throws IOException {
        try (var in = ChartUtilOutputTest.class.getResourceAsStream(file)) {
            assertNotNull(in, file);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
    }

    @Test
    @DisplayName("lineChart renders fourteen days, labelling every second one, exactly as before the refactor")
    void lineChartOutput() throws IOException {
        final var data = new LinkedHashMap<LocalDate, Long>();
        final LocalDate day = LocalDate.of(2026, 1, 5);
        final long[] values = { 3, 7, 2, 9, 4, 4, 11, 6, 8, 5, 12, 1, 7, 10 };
        for (int i = 0; i < values.length; i++) {
            data.put(day.plusDays(i), values[i]);
        }

        assertEquals(expected("line-chart.svg"), ChartUtil.lineChart(data, "Sessions per day", 480, 240));
    }

    @Test
    @DisplayName("horizontalBarChart renders escaped labels exactly as before the refactor")
    void horizontalBarChartOutput() throws IOException {
        final var data = new LinkedHashMap<String, Integer>();
        data.put("Algebra", 12);
        data.put("Geometry & <Shapes>", 5);
        data.put("Fractions", 9);

        assertEquals(expected("bar-chart.svg"), ChartUtil.horizontalBarChart(data, "By lesson", 400, 160));
    }

    @Test
    @DisplayName("donutChart renders a large-arc slice, two small ones and the legend exactly as before the refactor")
    void donutChartOutput() throws IOException {
        final var data = new LinkedHashMap<String, Integer>();
        data.put("Visible", 62);
        data.put("Hidden", 25);
        data.put("Deleted", 13);

        assertEquals(expected("donut-chart.svg"), ChartUtil.donutChart(data, "Comments", "100", 180));
    }
}
