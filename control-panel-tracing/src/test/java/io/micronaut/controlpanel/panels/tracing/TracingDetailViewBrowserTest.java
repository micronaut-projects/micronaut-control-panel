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

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.env.Environment;
import io.micronaut.controlpanel.testtracing.TestTraceInspector;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.tracing.opentelemetry.inspector.InspectedTrace;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Exercises the detail view JavaScript in a headless browser, with list responses held back to simulate a slow server.
 */
class TracingDetailViewBrowserTest {

    private static final Predicate<String> TRACE_LIST = url -> url.matches(".*/tracing-control-panel-controller/traces(\\?.*)?$");
    private static final long REFRESH_INTERVAL_MILLIS = 5_000;
    // Records the URL of each parsed JSON response once the page's handlers for them have run: the URL is recorded in a task posted
    // when the body is parsed, which runs after the microtasks of the promise handlers chained on that body
    private static final String COUNT_HANDLED_JSON = """
        window.handledJson = [];
        const json = Response.prototype.json;
        Response.prototype.json = function () {
            const url = this.url;
            const parsed = json.call(this);
            const handled = () => {
                const channel = new MessageChannel();
                channel.port1.onmessage = () => { window.handledJson.push(url); };
                channel.port2.postMessage(null);
            };
            parsed.then(handled, handled);
            return parsed;
        };
        """;

    private static Playwright playwright;
    private static Browser browser;

    @BeforeAll
    static void startBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    @AfterAll
    static void stopBrowser() {
        if (browser != null) {
            browser.close();
        }
        if (playwright != null) {
            playwright.close();
        }
    }

    @Test
    void slowListResponsesAreShownAndNotSupersededByAutoRefresh() {
        try (ApplicationContext ctx = ApplicationContext.builder(Environment.TEST)
                .properties(Map.of(TestTraceInspector.ENABLED, true, "tracing.opentelemetry.inspector.enabled", false,
                    "micronaut.server.port", -1))
                .start();
             EmbeddedServer server = ctx.getBean(EmbeddedServer.class).start();
             Page page = browser.newPage()) {
            page.addInitScript(COUNT_HANDLED_JSON);
            TestTraceInspector inspector = ctx.getBean(TestTraceInspector.class);
            inspector.add(TestTraces.books(Instant.now().minusSeconds(30)));

            page.clock().install();
            page.navigate(server.getURL() + "/control-panel/tracing");
            assertThat(page.locator("[data-tracing-row]")).hasCount(1);

            // hold every list response from now on, as a server slower than the refresh interval would
            List<Route> held = new CopyOnWriteArrayList<>();
            page.route(TRACE_LIST, held::add);
            page.click("[data-tracing-auto-refresh]");
            inspector.add(TestTraces.failedOrder(Instant.now().minusSeconds(1)));

            page.clock().runFor(REFRESH_INTERVAL_MILLIS);
            page.waitForCondition(() -> held.size() == 1);
            for (int i = 0; i < 3; i++) {
                page.clock().runFor(REFRESH_INTERVAL_MILLIS);
            }
            assertEquals(1, held.size(), "an automatic refresh must not supersede the pending request");

            held.get(0).resume();
            assertThat(page.locator("[data-tracing-row]")).hasCount(2);

            // a filter change supersedes a pending request, and the superseded response is then ignored
            page.clock().runFor(REFRESH_INTERVAL_MILLIS);
            page.waitForCondition(() -> held.size() == 2);
            page.fill("[data-tracing-search]", "orders");
            page.clock().runFor(300);
            page.waitForCondition(() -> held.size() == 3);
            held.get(2).resume();
            assertThat(page.locator("[data-tracing-row]")).hasCount(1);
            assertThat(page.locator("[data-tracing-row] a")).hasText("POST /orders");
            // count only the unfiltered list responses, so a late record of the filtered one cannot end the wait early
            long handled = handledUnfilteredLists(page);
            held.get(1).resume();
            page.waitForCondition(() -> handledUnfilteredLists(page) > handled);
            assertThat(page.locator("[data-tracing-row]")).hasCount(1);
            assertThat(page.locator("[data-tracing-summary]")).hasText("1 of 2 traces");
        }
    }

    @Test
    void autoRefreshKeepsKeyboardFocusOnTheSameTrace() {
        try (ApplicationContext ctx = ApplicationContext.builder(Environment.TEST)
                .properties(Map.of(TestTraceInspector.ENABLED, true, "tracing.opentelemetry.inspector.enabled", false,
                    "micronaut.server.port", -1))
                .start();
             EmbeddedServer server = ctx.getBean(EmbeddedServer.class).start();
             Page page = browser.newPage()) {
            page.addInitScript(COUNT_HANDLED_JSON);
            TestTraceInspector inspector = ctx.getBean(TestTraceInspector.class);
            InspectedTrace booksTrace = TestTraces.books(Instant.now().minusSeconds(30));
            inspector.add(booksTrace);
            String books = booksTrace.summary().traceId();

            page.clock().install();
            page.navigate(server.getURL() + "/control-panel/tracing");
            assertThat(page.locator("[data-tracing-row]")).hasCount(1);
            page.click("[data-tracing-auto-refresh]");
            page.focus("[data-tracing-open=\"" + books + "\"]");

            // a newer trace moves the focused one down a row
            inspector.add(TestTraces.failedOrder(Instant.now().minusSeconds(1)));
            long handled = handledUnfilteredLists(page);
            page.clock().runFor(REFRESH_INTERVAL_MILLIS);
            page.waitForCondition(() -> handledUnfilteredLists(page) > handled);
            assertThat(page.locator("[data-tracing-row]")).hasCount(2);
            assertEquals(books, page.evaluate("document.activeElement.getAttribute('data-tracing-open')"));
        }
    }

    private static long handledUnfilteredLists(Page page) {
        List<?> urls = (List<?>) page.evaluate("window.handledJson");
        return urls.stream().map(String::valueOf).filter(url -> TRACE_LIST.test(url) && !url.contains("name=")).count();
    }
}
