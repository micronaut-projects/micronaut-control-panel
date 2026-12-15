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
package io.micronaut.controlpanel.testtracing;

import io.micronaut.context.annotation.Requires;
import io.micronaut.tracing.opentelemetry.inspector.InspectedTrace;
import io.micronaut.tracing.opentelemetry.inspector.TraceInspector;
import io.micronaut.tracing.opentelemetry.inspector.TraceQuery;
import io.micronaut.tracing.opentelemetry.inspector.TraceSummary;
import jakarta.inject.Singleton;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * An in-memory {@link TraceInspector} that behaves like the Micronaut Tracing one: traces are listed in reverse
 * completion order and the query limit keeps the most recently completed ones.
 */
@Singleton
@Requires(property = TestTraceInspector.ENABLED, value = "true")
public final class TestTraceInspector implements TraceInspector {

    public static final String ENABLED = "test.trace-inspector.enabled";

    private final List<InspectedTrace> completed = new ArrayList<>();

    public synchronized void add(InspectedTrace trace) {
        completed.add(trace);
    }

    @Override
    public synchronized List<TraceSummary> traces(TraceQuery query) {
        List<TraceSummary> result = new ArrayList<>();
        for (int i = completed.size() - 1; i >= 0; i--) {
            TraceSummary summary = completed.get(i).summary();
            if (query.matches(summary)) {
                result.add(summary);
                if (query.limit() > 0 && result.size() >= query.limit()) {
                    break;
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public synchronized Optional<InspectedTrace> trace(String traceId) {
        return completed.stream().filter(trace -> trace.summary().traceId().equals(traceId)).findFirst();
    }

    @Override
    public synchronized void clear() {
        completed.clear();
    }
}
