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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Builds sample traces, shaped like the ones the Micronaut Tracing inspector retains for HTTP requests.
 */
final class TestTraces {

    private static final long NANOS_PER_MILLI = 1_000_000L;

    private TestTraces() {
    }

    /**
     * A 120 ms GET /books trace: a handler span with a nested query, and a cache lookup after it.
     */
    static InspectedTrace books(Instant start) {
        String traceId = id(32);
        long t0 = nanos(start);
        String root = id(16);
        String handler = id(16);
        InspectedSpan rootSpan = span(root, null, "GET /books", "SERVER", t0, 0, 120, "UNSET", null, Map.of(
            "http.request.method", "GET",
            "http.route", "/books",
            "url.path", "/books",
            "http.response.status_code", 200L), List.of());
        List<InspectedSpan> spans = List.of(
            rootSpan,
            span(handler, root, "BookRepository.findAll", "INTERNAL", t0, 10, 95, "UNSET", null, Map.of(), List.of()),
            span(id(16), handler, "SELECT books", "CLIENT", t0, 30, 90, "UNSET", null, Map.of("db.system", "h2"),
                List.of(new InspectedSpan.Event("rows fetched", t0 + 90 * NANOS_PER_MILLI, Map.of("rows", 42L)))),
            span(id(16), root, "cache lookup", "INTERNAL", t0, 100, 110, "UNSET", null, Map.of(), List.of())
        );
        return trace(traceId, "GET", "/books", 200, t0, 120, spans, false);
    }

    /**
     * A 40 ms POST /orders trace that fails with an exception.
     */
    static InspectedTrace failedOrder(Instant start) {
        String traceId = id(32);
        long t0 = nanos(start);
        String root = id(16);
        IllegalStateException exception = new IllegalStateException("Out of stock");
        StringWriter stacktrace = new StringWriter();
        exception.printStackTrace(new PrintWriter(stacktrace));
        List<InspectedSpan> spans = List.of(
            span(root, null, "POST /orders", "SERVER", t0, 0, 40, "ERROR", null, Map.of(
                "http.request.method", "POST",
                "http.route", "/orders",
                "url.path", "/orders",
                "http.response.status_code", 500L), List.of()),
            span(id(16), root, "OrderController.create", "INTERNAL", t0, 5, 35, "ERROR", "Out of stock", Map.of(),
                List.of(new InspectedSpan.Event("exception", t0 + 30 * NANOS_PER_MILLI, Map.of(
                    "exception.type", exception.getClass().getName(),
                    "exception.message", exception.getMessage(),
                    "exception.stacktrace", stacktrace.toString()))))
        );
        return trace(traceId, "POST", "/orders", 500, t0, 40, spans, true);
    }

    private static InspectedTrace trace(String traceId, String method, String route, int status, long startNanos,
                                        long durationMillis, List<InspectedSpan> spans, boolean error) {
        var summary = new TraceSummary(traceId, method + " " + route, "bookstore", method, route, route, status,
            startNanos, durationMillis * NANOS_PER_MILLI, spans.size(), 0, error);
        return new InspectedTrace(summary, spans.stream().sorted(Comparator.comparingLong(InspectedSpan::startEpochNanos)).toList());
    }

    private static InspectedSpan span(String spanId, String parentSpanId, String name, String kind, long traceStart,
                                      long startMillis, long endMillis, String status, String statusDescription,
                                      Map<String, Object> attributes, List<InspectedSpan.Event> events) {
        return new InspectedSpan(spanId, parentSpanId, false, name, kind,
            traceStart + startMillis * NANOS_PER_MILLI, traceStart + endMillis * NANOS_PER_MILLI,
            status, statusDescription, "control-panel-test", attributes, events, List.of());
    }

    private static long nanos(Instant instant) {
        return instant.getEpochSecond() * 1_000_000_000L + instant.getNano();
    }

    private static String id(int length) {
        StringBuilder id = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            id.append(Character.forDigit(ThreadLocalRandom.current().nextInt(16), 16));
        }
        return id.toString();
    }
}
