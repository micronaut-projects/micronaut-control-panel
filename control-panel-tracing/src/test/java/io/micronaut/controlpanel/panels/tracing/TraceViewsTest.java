/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.controlpanel.panels.tracing;

import io.micronaut.tracing.opentelemetry.inspector.InspectedSpan;
import io.micronaut.tracing.opentelemetry.inspector.InspectedTrace;
import io.micronaut.tracing.opentelemetry.inspector.TraceSummary;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TraceViewsTest {

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";

    @Test
    void deeplyNestedTracesDoNotOverflowTheStack() {
        int depth = 50_000;
        List<InspectedSpan> spans = new ArrayList<>(depth);
        for (int i = 0; i < depth; i++) {
            spans.add(span(spanId(i), i == 0 ? null : spanId(i - 1), i, depth * 2L - i));
        }
        var trace = new InspectedTrace(
            new TraceSummary(TRACE_ID, "root", null, null, null, null, null, 0, depth * 2L, depth, 0, false),
            spans);

        List<TraceViews.SpanRow> rows = TraceViews.detail(trace, new TracingControlPanelConfiguration()).spans();

        assertEquals(depth, rows.size());
        assertEquals(depth - 1, rows.get(depth - 1).depth());
        assertEquals(spanId(depth - 1), rows.get(depth - 1).spanId());
    }

    @Test
    void childrenAreOrderedByStartAndCyclesAreStillListed() {
        List<InspectedSpan> spans = List.of(
            span("a", null, 0, 100),
            span("c", "a", 50, 60),
            span("b", "a", 10, 40),
            span("d", "b", 20, 30),
            // a parent cycle that no root reaches
            span("x", "y", 70, 80),
            span("y", "x", 75, 85)
        );
        var trace = new InspectedTrace(
            new TraceSummary(TRACE_ID, "a", null, null, null, null, null, 0, 100, spans.size(), 0, false),
            spans);

        List<TraceViews.SpanRow> rows = TraceViews.detail(trace, new TracingControlPanelConfiguration()).spans();

        assertEquals(List.of("a", "b", "d", "c", "x", "y"), rows.stream().map(TraceViews.SpanRow::spanId).toList());
        assertEquals(List.of(0, 1, 2, 1, 0, 1), rows.stream().map(TraceViews.SpanRow::depth).toList());
    }

    private static InspectedSpan span(String spanId, String parentSpanId, long start, long end) {
        return new InspectedSpan(spanId, parentSpanId, false, spanId, "INTERNAL", start, end, "UNSET", null,
            "test", Map.of(), List.of(), List.of());
    }

    private static String spanId(int i) {
        return String.format("%016x", i);
    }
}
