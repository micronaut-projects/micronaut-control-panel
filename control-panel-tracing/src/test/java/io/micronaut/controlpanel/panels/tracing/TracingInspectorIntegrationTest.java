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

import io.micronaut.context.ApplicationContext;
import io.micronaut.context.env.Environment;
import io.micronaut.controlpanel.testtracing.GreetingController;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.tracing.opentelemetry.inspector.TraceInspector;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Starts an application with the unmodified Micronaut Tracing inspector and HTTP server instrumentation, as an
 * application adds them, and reads a traced request back through the panel. Requests are sent with the JDK HTTP client,
 * as a browser would send them, so that only the server side is traced.
 */
class TracingInspectorIntegrationTest {

    private static final String TRACES = "/control-panel/tracing-control-panel-controller/traces";
    private static final Argument<Map<String, Object>> JSON_OBJECT = Argument.mapOf(String.class, Object.class);

    @Test
    @SuppressWarnings("unchecked")
    void tracedRequestsAreListedAndShownThroughThePanel() throws Exception {
        try (ApplicationContext ctx = ApplicationContext.builder(Environment.TEST)
                .properties(Map.of(
                    "tracing.opentelemetry.inspector.enabled", true,
                    "otel.traces.exporter", "none",
                    // the documented exclusion of the control panel's own requests
                    "otel.exclusions", List.of("/control-panel(/.*)?"),
                    GreetingController.ENABLED, true,
                    "micronaut.server.port", -1))
                .start();
             EmbeddedServer server = ctx.getBean(EmbeddedServer.class).start();
             HttpClient client = HttpClient.newHttpClient()) {
            assertTrue(ctx.containsBean(TraceInspector.class));
            assertTrue(ctx.containsBean(TracingControlPanel.class));
            JsonMapper json = ctx.getBean(JsonMapper.class);

            assertEquals("Hello world", get(client, server, "/greetings/world"));

            Map<String, Object> trace = awaitSingleTrace(client, server, json);
            assertEquals("GET /greetings/{name}", trace.get("name"));
            assertEquals("GET", trace.get("httpMethod"));
            assertEquals("/greetings/{name}", trace.get("route"));
            assertEquals(200, trace.get("httpStatus"));
            assertEquals(2, trace.get("spanCount"));
            assertFalse((Boolean) trace.get("error"));

            Map<String, Object> detail = json.readValue(get(client, server, TRACES + "/" + trace.get("traceId")), JSON_OBJECT);
            List<Map<String, Object>> spans = (List<Map<String, Object>>) detail.get("spans");
            assertEquals(List.of("GET /greetings/{name}", "compose greeting"), spans.stream().map(span -> span.get("name")).toList());
            assertEquals(List.of("SERVER", "INTERNAL"), spans.stream().map(span -> span.get("kind")).toList());
            assertEquals(List.of(0, 1), spans.stream().map(span -> span.get("depth")).toList());
            assertEquals(List.of(Map.of("key", "greeting.name", "value", "world")), spans.get(1).get("attributes"));

            String index = get(client, server, "/control-panel");
            assertTrue(index.contains("data-tracing-retained>1<"), "the control panel requests are excluded from tracing");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> awaitSingleTrace(HttpClient client, EmbeddedServer server, JsonMapper json) throws Exception {
        // the server span ends once the response is written, which can be just after the client has read it
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (true) {
            Map<String, Object> list = json.readValue(get(client, server, TRACES), JSON_OBJECT);
            List<Map<String, Object>> traces = (List<Map<String, Object>>) list.getOrDefault("traces", List.of());
            if (!traces.isEmpty() || Instant.now().isAfter(deadline)) {
                assertEquals(1, traces.size(), "only the application request is traced: " + traces);
                assertEquals(1, list.get("retained"));
                return traces.get(0);
            }
            Thread.sleep(50);
        }
    }

    private static String get(HttpClient client, EmbeddedServer server, String path) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(server.getURL() + path)).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), path);
        return response.body();
    }
}
