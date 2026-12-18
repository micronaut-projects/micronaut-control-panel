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
package io.micronaut.controlpanel.panels.testing;

import io.micronaut.context.BeanProvider;
import io.micronaut.context.env.Environment;
import io.micronaut.core.annotation.Internal;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import jakarta.inject.Singleton;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Finds the continuous testing process of the project and the latest state of its report.
 *
 * <p>Continuous testing runs in a process of its own, the test mode of the development runtime, whose
 * {@code micronaut-dev-test-report} writes {@code index.html} and {@code state.json} to its report directory whenever
 * a run starts or finishes. When the LiveReload server of that process runs, it serves the directory, by default at
 * {@code http://localhost:35729/tests/}.</p>
 *
 * <p>The resolver reads {@code state.json} from the report directory: the one configured, the one
 * {@code micronaut.dev.test.html-report} names, or the first of the directories the build plugins use that holds a
 * report. The process runs when the report names a live process, by its id, {@code pid}, and the instant it started,
 * {@code pidStartedAt}, or else when its LiveReload server serves the report of the project. Once the process a report
 * names has exited, a newer run of the project may serve its report live: the resolver then shows that report.</p>
 *
 * <p>An implementation detail of the panel, which follows the report of the development runtime as it evolves.</p>
 *
 * @since 2.3.0
 */
@Internal
@Singleton
final class ContinuousTestingStatusResolver {

    /**
     * The property naming the report directory of continuous testing.
     */
    static final String HTML_REPORT_PROPERTY = "micronaut.dev.test.html-report";

    /**
     * The property naming the path the LiveReload server serves the report at.
     */
    static final String HTML_REPORT_PATH_PROPERTY = "micronaut.dev.test.html-report-path";

    /**
     * The report directories of the build plugins and of the development runtime, relative to the project directory,
     * in the order they are looked for.
     */
    static final List<String> DEFAULT_REPORT_DIRECTORIES = List.of(
        // ./gradlew mnTest
        "build/reports/tests/mnTest",
        // mvn mn:test
        "target/micronaut-dev/test-report",
        // pyronaut test -t
        "__pyronaut__/reports/tests",
        // micronaut-dev itself
        "build/micronaut-dev/test-report"
    );

    static final String STATE_FILE = "state.json";
    static final String INDEX_FILE = "index.html";
    static final String DEFAULT_REPORT_PATH = "/tests/";

    private static final Logger LOG = LoggerFactory.getLogger(ContinuousTestingStatusResolver.class);
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");
    // the report of a very large suite holds a few hundred bytes a test
    private static final long MAX_STATE_BYTES = 4L * 1024 * 1024;
    private static final int MAX_HISTORY = 10;
    private static final String FAILED = "failed";
    private static final String ERRORED = "errored";
    private static final String GENERATED_AT = "generatedAt";
    private static final long PROBE_TTL_NANOS = 1_000_000_000L;
    // the start instant of a process is known to the millisecond on some systems, to the clock tick on others
    private static final Duration PID_START_TOLERANCE = Duration.ofSeconds(1);

    private final ContinuousTestingConfiguration configuration;
    private final Environment properties;
    private final BeanProvider<JsonMapper> jsonMapper;
    private final AtomicReference<@Nullable CachedState> cached = new AtomicReference<>();
    private final Map<ProbeKey, CachedProbe> probes = new ConcurrentHashMap<>();

    /**
     * @param configuration The panel's configuration
     * @param properties The environment of the application
     * @param jsonMapper Reads the reports, when the application has a JSON implementation
     */
    ContinuousTestingStatusResolver(ContinuousTestingConfiguration configuration,
                                    Environment properties,
                                    BeanProvider<JsonMapper> jsonMapper) {
        this.configuration = configuration;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Finds the status of continuous testing.
     *
     * @return The status
     */
    ContinuousTestingStatus resolve() {
        Path projectDirectory = projectDirectory();
        Path reportDirectory = reportDirectory(projectDirectory);
        Path stateFile = reportDirectory == null ? null : reportDirectory.resolve(STATE_FILE);
        JsonNode state = stateFile == null ? null : readState(stateFile);
        // the report names its project after the project directory: the live report of another project is not this one's
        Path directoryName = projectDirectory.getFileName();
        String expectedProject = directoryName == null ? null : directoryName.toString();
        String reported = state == null ? null : text(state, "project");
        String project = reported == null ? expectedProject : reported;

        Liveness liveness = liveness(state, reported, expectedProject);
        state = liveness.state();
        boolean running = liveness.running();

        Path index = reportDirectory == null ? null : reportDirectory.resolve(INDEX_FILE);
        String reportFile = index != null && Files.isRegularFile(index) ? index.toAbsolutePath().normalize().toString() : null;
        List<ContinuousTestingStatus.Command> commands = commands(projectDirectory);
        if (state == null) {
            return new ContinuousTestingStatus(running, liveness.mayBeRunning(), liveness.liveUrl(), reportFile, project,
                null, false, 0, null, List.of(), List.of(), 0, null, commands);
        }
        List<ContinuousTestingStatus.Failure> failures = new ArrayList<>();
        int failureCount = failures(state, failures);
        boolean runInProgress = running && object(state, "running") != null;
        Integer finished = intValue(state, "finished");
        return new ContinuousTestingStatus(
            running,
            liveness.mayBeRunning(),
            liveness.liveUrl(),
            reportFile,
            project,
            text(state, GENERATED_AT),
            runInProgress,
            finished == null ? 0 : finished,
            run(object(state, "last")),
            history(state),
            List.copyOf(failures),
            failureCount,
            compileFailure(object(state, "compileFailure")),
            commands
        );
    }

    /**
     * Whether continuous testing of the project runs: by the process its report names, else by probing the live
     * report.
     *
     * @param state The report in the report directory, when there is one
     * @param reported The project the report names
     * @param expectedProject The project the panel shows
     * @return Whether it runs, and the report to show
     */
    private Liveness liveness(@Nullable JsonNode state, @Nullable String reported, @Nullable String expectedProject) {
        Boolean processAlive = state == null ? null : reportedProcessAlive(state);
        if (state != null && Boolean.TRUE.equals(processAlive)) {
            // the process of another project's report is not this project's
            boolean running = sameProject(reported, expectedProject);
            return new Liveness(running, false, running ? processReportUrl(state, expectedProject) : null, state);
        }
        if (state != null && processAlive != null) {
            return afterExitedProcess(state, expectedProject);
        }
        String url = reportUrl(state);
        Probe probe = url == null ? Probe.NONE : serves(url, expectedProject);
        if (probe.project() == Served.THIS_PROJECT) {
            // the report the live process serves is current, a report in the report directory may not be
            return new Liveness(true, false, url, probe.state());
        }
        // a live report that does not name its project may be another project's, and a process whose LiveReload
        // server could not start, or that runs without one, is only seen by its report: neither tells whether
        // continuous testing of this project runs
        boolean mayBeRunning = probe.project() == Served.UNKNOWN_PROJECT || state != null && !bool(state, "live");
        return new Liveness(false, mayBeRunning, null, state);
    }

    /**
     * Whether continuous testing of the project runs, once the process a report names has exited: a newer run, which
     * writes its report elsewhere, may serve it live.
     *
     * @param state The report of the process that exited
     * @param expectedProject The project the panel shows
     * @return Whether it runs, and the report to show
     */
    private Liveness afterExitedProcess(JsonNode state, @Nullable String expectedProject) {
        for (String url : liveReportUrls(state)) {
            Probe probe = serves(url, expectedProject);
            JsonNode served = probe.state();
            if (probe.project() == Served.THIS_PROJECT && served != null && newerRun(served, state)) {
                return new Liveness(true, false, url, served);
            }
        }
        return new Liveness(false, false, null, state);
    }

    /**
     * The address of the live report of a running process that a report names.
     *
     * @param state The report
     * @param expectedProject The project the panel shows
     * @return The address, or null when the report is not served live
     */
    private @Nullable String processReportUrl(JsonNode state, @Nullable String expectedProject) {
        String configuredUrl = loopbackUrl(configuration.reportUrl());
        if (configuredUrl != null) {
            return configuredUrl;
        }
        if (!bool(state, "live")) {
            return null;
        }
        String named = loopbackUrl(text(state, "url"));
        if (named != null) {
            return named;
        }
        // a report served live that does not name its address: the default one, when it serves it
        String fallback = reportUrl(state);
        return fallback != null && serves(fallback, expectedProject).project() == Served.THIS_PROJECT ? fallback : null;
    }

    /**
     * The addresses a newer run may serve its report at: the one the report names, and the configured or default one.
     *
     * @param state The report of a process that exited
     * @return The loopback addresses, without duplicates
     */
    private List<String> liveReportUrls(JsonNode state) {
        Set<String> urls = new LinkedHashSet<>();
        String named = loopbackUrl(text(state, "url"));
        if (named != null) {
            urls.add(named);
        }
        String standard = reportUrl(null);
        if (standard != null) {
            urls.add(standard);
        }
        return List.copyOf(urls);
    }

    /**
     * Whether a served report is that of a run newer than the one of a report whose process exited: not one whose
     * process exited too, nor one written before it.
     *
     * @param served The served report
     * @param exited The report of the process that exited
     * @return Whether the served report is of a newer run
     */
    private static boolean newerRun(JsonNode served, JsonNode exited) {
        if (Boolean.FALSE.equals(reportedProcessAlive(served))) {
            return false;
        }
        Instant servedAt = instant(text(served, GENERATED_AT));
        Instant exitedAt = instant(text(exited, GENERATED_AT));
        return servedAt == null || exitedAt == null || !servedAt.isBefore(exitedAt);
    }

    private static @Nullable Boolean reportedProcessAlive(JsonNode state) {
        Long pid = longValue(state, "pid");
        Instant pidStartedAt = instant(text(state, "pidStartedAt"));
        return pid == null || pidStartedAt == null ? null : processAlive(pid, pidStartedAt);
    }

    private static List<ContinuousTestingStatus.Run> history(JsonNode state) {
        JsonNode historyNode = array(state, "history");
        if (historyNode == null) {
            return List.of();
        }
        List<ContinuousTestingStatus.Run> history = new ArrayList<>();
        for (JsonNode run : historyNode.values()) {
            if (history.size() == MAX_HISTORY) {
                break;
            }
            ContinuousTestingStatus.Run parsed = run(run);
            if (parsed != null) {
                history.add(parsed);
            }
        }
        return List.copyOf(history);
    }

    /**
     * @return The project directory the report directories resolve against
     */
    Path projectDirectory() {
        String configured = configuration.projectDirectory();
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        return Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
    }

    /**
     * The report directory: the one configured, or the one {@code micronaut.dev.test.html-report} names, else the
     * directory of the build plugins with the latest report.
     *
     * @param projectDirectory The project directory
     * @return The report directory, or null when there is none
     */
    @Nullable Path reportDirectory(Path projectDirectory) {
        String configured = configuration.reportDirectory();
        if (configured == null || configured.isBlank()) {
            configured = properties.getProperty(HTML_REPORT_PROPERTY, String.class).orElse(null);
        }
        if (configured != null && !configured.isBlank()) {
            return projectDirectory.resolve(configured).normalize();
        }
        Path latest = null;
        long latestModified = Long.MIN_VALUE;
        for (String candidate : DEFAULT_REPORT_DIRECTORIES) {
            Path directory = projectDirectory.resolve(candidate);
            Path state = directory.resolve(STATE_FILE);
            if (Files.isRegularFile(state)) {
                long modified = lastModified(state);
                if (latest == null || modified > latestModified) {
                    latest = directory;
                    latestModified = modified;
                }
            }
        }
        return latest;
    }

    /**
     * The address to look for the live report at.
     *
     * @param state The state of the report, when there is one
     * @return The address, ending with a slash, or null when it is not a loopback HTTP address
     */
    @Nullable String reportUrl(@Nullable JsonNode state) {
        String configured = configuration.reportUrl();
        if (configured != null && !configured.isBlank()) {
            return loopbackUrl(configured);
        }
        String named = state == null ? null : loopbackUrl(text(state, "url"));
        if (named != null) {
            return named;
        }
        String path = properties.getProperty(HTML_REPORT_PATH_PROPERTY, String.class).orElse(DEFAULT_REPORT_PATH).strip();
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        return loopbackUrl("http://localhost:" + configuration.liveReloadPort() + path);
    }

    /**
     * Whether a LiveReload server serves the report of the project at an address.
     *
     * @param url The address of the report
     * @param project The project the report must belong to, or null when it is not known
     * @return Whose report the address serves, and that report
     */
    Probe serves(String url, @Nullable String project) {
        long now = System.nanoTime();
        ProbeKey key = new ProbeKey(url, project);
        CachedProbe last = probes.get(key);
        if (last != null && now - last.probedAt < PROBE_TTL_NANOS) {
            return last.probe;
        }
        Probe probe = probe(url, project);
        // a panel probes one or two addresses: forget those it no longer probes
        probes.values().removeIf(cachedProbe -> now - cachedProbe.probedAt >= PROBE_TTL_NANOS);
        probes.put(key, new CachedProbe(probe, now));
        return probe;
    }

    private Probe probe(String url, @Nullable String project) {
        JsonNode state = fetchState(url + STATE_FILE);
        if (state == null) {
            return Probe.NONE;
        }
        // a report names its version: anything else is not one
        JsonNode version = state.get("version");
        if (version == null || !version.isNumber()) {
            return Probe.NONE;
        }
        String served = text(state, "project");
        if (served == null || served.isBlank() || project == null || project.isBlank()) {
            // a report that does not name its project, as older ones do, may be of any project on the same port
            return new Probe(Served.UNKNOWN_PROJECT, null);
        }
        // the report of another project on the same port is not this project's
        return served.equals(project) ? new Probe(Served.THIS_PROJECT, state) : Probe.NONE;
    }

    private @Nullable JsonNode readState(Path stateFile) {
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(stateFile, BasicFileAttributes.class);
        } catch (IOException e) {
            return null;
        }
        FileTime modified = attributes.lastModifiedTime();
        long size = attributes.size();
        // the report replaces state.json with a move: a new file, whose key changes where the file system has keys
        Object key = attributes.fileKey();
        CachedState current = cached.get();
        if (current != null && current.file.equals(stateFile) && current.modified.equals(modified) && current.size == size
            && key != null && key.equals(current.key)) {
            return current.state;
        }
        if (size > MAX_STATE_BYTES) {
            LOG.debug("The continuous testing report {} is too large to read: {} bytes", stateFile, size);
            return null;
        }
        JsonNode state;
        try (InputStream in = Files.newInputStream(stateFile)) {
            state = parse(in);
        } catch (IOException e) {
            // a report being replaced, or one of another version
            LOG.debug("Cannot read the continuous testing report {}: {}", stateFile, e.getMessage());
            return null;
        }
        if (state != null) {
            cached.set(new CachedState(stateFile, key, modified, size, state));
        }
        return state;
    }

    private @Nullable JsonNode fetchState(String url) {
        HttpURLConnection connection = null;
        try {
            int timeout = (int) Math.max(1, Math.min(Integer.MAX_VALUE, configuration.probeTimeout().toMillis()));
            connection = (HttpURLConnection) new URI(url).toURL().openConnection(Proxy.NO_PROXY);
            connection.setConnectTimeout(timeout);
            connection.setReadTimeout(timeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK || connection.getContentLengthLong() > MAX_STATE_BYTES) {
                return null;
            }
            try (InputStream in = connection.getInputStream()) {
                return parse(in);
            }
        } catch (IOException | URISyntaxException | IllegalArgumentException e) {
            LOG.trace("No continuous testing report at {}: {}", url, e.getMessage());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Reads a report, as it streams in: one larger than {@link #MAX_STATE_BYTES} is not read to its end.
     *
     * @param in The report
     * @return The report, or null when it is not a JSON object
     * @throws IOException When it cannot be read, is not JSON, or is too large
     */
    private @Nullable JsonNode parse(InputStream in) throws IOException {
        // without a JSON implementation, the panel still tells how to start continuous testing
        JsonMapper mapper = jsonMapper.find(null).orElseThrow(() -> new IOException("The application has no JsonMapper"));
        JsonNode state;
        try {
            state = mapper.readValue(new LimitedInputStream(in, MAX_STATE_BYTES), JsonNode.class);
        } catch (RuntimeException e) {
            // Jackson 3 reports a failure to read or parse with an unchecked exception
            throw new IOException(e.getMessage(), e);
        }
        return state != null && state.isObject() ? state : null;
    }

    /**
     * An HTTP address on the loopback interface, ending with a slash: the panel neither probes nor links to anything
     * else a report names.
     */
    static @Nullable String loopbackUrl(@Nullable String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(url.strip());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getRawUserInfo() != null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || !LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
                return null;
            }
            String normalized = uri.toString();
            return normalized.endsWith("/") ? normalized : normalized + "/";
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private int failures(JsonNode state, List<ContinuousTestingStatus.Failure> failures) {
        JsonNode classes = array(state, "classes");
        if (classes == null) {
            return 0;
        }
        int count = 0;
        int max = Math.max(0, configuration.maxFailures());
        for (JsonNode testClass : classes.values()) {
            JsonNode tests = array(testClass, "tests");
            if (tests != null) {
                count += classFailures(text(testClass, "name"), tests, failures, max);
            }
        }
        return count;
    }

    private static int classFailures(@Nullable String className, JsonNode tests,
                                     List<ContinuousTestingStatus.Failure> failures, int max) {
        int count = 0;
        for (JsonNode test : tests.values()) {
            String status = text(test, "status");
            if (!FAILED.equals(status) && !ERRORED.equals(status)) {
                continue;
            }
            count++;
            if (failures.size() < max) {
                String displayName = text(test, "displayName");
                failures.add(new ContinuousTestingStatus.Failure(
                    className == null ? "" : className,
                    displayName == null ? String.valueOf(text(test, "name")) : displayName,
                    status,
                    firstLine(text(test, "message"))
                ));
            }
        }
        return count;
    }

    private static ContinuousTestingStatus.@Nullable Run run(@Nullable JsonNode run) {
        if (run == null || !run.isObject()) {
            return null;
        }
        Long duration = longValue(run, "durationMillis");
        return new ContinuousTestingStatus.Run(
            intOrZero(run, "passed"),
            intOrZero(run, FAILED),
            intOrZero(run, ERRORED),
            intOrZero(run, "skipped"),
            duration == null ? 0 : duration,
            text(run, "selection"),
            text(run, "startedAt"),
            bool(run, "cancelled"),
            // a report written before runs told whether they ran every selected test is taken to tell of complete runs
            !isFalse(run, "complete")
        );
    }

    private static @Nullable List<String> compileFailure(@Nullable JsonNode failure) {
        if (failure == null) {
            return null;
        }
        List<String> diagnostics = new ArrayList<>();
        JsonNode nodes = array(failure, "diagnostics");
        if (nodes != null) {
            for (JsonNode diagnostic : nodes.values()) {
                String file = text(diagnostic, "file");
                Integer line = intValue(diagnostic, "line");
                String message = firstLine(text(diagnostic, "message"));
                StringBuilder text = new StringBuilder();
                if (file != null) {
                    text.append(file);
                    if (line != null && line > 0) {
                        text.append(':').append(line);
                    }
                    text.append(": ");
                }
                text.append(message == null ? "" : message);
                diagnostics.add(text.toString());
            }
        }
        return List.copyOf(diagnostics);
    }

    /**
     * The commands that start continuous testing, those of the build tools the project uses first.
     *
     * @param projectDirectory The project directory
     * @return The commands
     */
    static List<ContinuousTestingStatus.Command> commands(Path projectDirectory) {
        boolean gradle = exists(projectDirectory, "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts");
        boolean maven = exists(projectDirectory, "pom.xml");
        boolean pyronaut = exists(projectDirectory, "pyproject.toml");
        List<ContinuousTestingStatus.Command> all = List.of(
            new ContinuousTestingStatus.Command("Gradle", exists(projectDirectory, "gradlew") || !gradle ? "./gradlew mnTest" : "gradle mnTest", gradle),
            new ContinuousTestingStatus.Command("Maven", exists(projectDirectory, "mvnw") ? "./mvnw mn:test" : "mvn mn:test", maven),
            new ContinuousTestingStatus.Command("Pyronaut", "pyronaut test -t", pyronaut)
        );
        List<ContinuousTestingStatus.Command> ordered = new ArrayList<>();
        all.stream().filter(ContinuousTestingStatus.Command::detected).forEach(ordered::add);
        all.stream().filter(command -> !command.detected()).forEach(ordered::add);
        return List.copyOf(ordered);
    }

    private static boolean exists(Path directory, String... names) {
        for (String name : names) {
            if (Files.exists(directory.resolve(name))) {
                return true;
            }
        }
        return false;
    }

    private static long lastModified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return Long.MIN_VALUE;
        }
    }

    private static @Nullable String firstLine(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String stripped = text.strip();
        int newline = stripped.indexOf('\n');
        return newline < 0 ? stripped : stripped.substring(0, newline).strip();
    }

    private static @Nullable JsonNode field(JsonNode node, String name) {
        return node.isObject() ? node.get(name) : null;
    }

    private static @Nullable String text(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isString() ? value.getStringValue() : null;
    }

    private static @Nullable Long longValue(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isNumber() ? value.getLongValue() : null;
    }

    private static @Nullable Integer intValue(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isNumber() ? value.getIntValue() : null;
    }

    private static int intOrZero(JsonNode node, String name) {
        Integer value = intValue(node, name);
        return value == null ? 0 : value;
    }

    private static boolean sameProject(@Nullable String reported, @Nullable String expected) {
        // the report in this project's own directory: one that does not name its project is taken to be this project's
        return reported == null || reported.isBlank() || expected == null || expected.isBlank() || reported.equals(expected);
    }

    /**
     * Whether the process a report names runs: a process started at another time is another one with the same, reused,
     * id.
     *
     * @param pid The id of the process
     * @param startedAt When it started
     * @return Whether it runs, or null when the system does not tell when the process with that id started
     */
    private static @Nullable Boolean processAlive(long pid, Instant startedAt) {
        ProcessHandle handle = ProcessHandle.of(pid).filter(ProcessHandle::isAlive).orElse(null);
        if (handle == null) {
            return false;
        }
        return handle.info().startInstant()
            .map(started -> Duration.between(started, startedAt).abs().compareTo(PID_START_TOLERANCE) <= 0)
            .orElse(null);
    }

    private static @Nullable Instant instant(@Nullable String text) {
        if (text == null) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean bool(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isBoolean() && value.getBooleanValue();
    }

    private static boolean isFalse(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isBoolean() && !value.getBooleanValue();
    }

    private static @Nullable JsonNode array(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isArray() ? value : null;
    }

    private static @Nullable JsonNode object(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value != null && value.isObject() ? value : null;
    }

    /**
     * The state last read from a report file, kept while the file is unchanged.
     *
     * @param file The state file
     * @param key The key of the file in its file system, or null
     * @param modified When it was last modified
     * @param size Its size
     * @param state What it holds
     */
    private record CachedState(Path file, @Nullable Object key, FileTime modified, long size, JsonNode state) {
    }

    /**
     * An address probed for the report of a project.
     *
     * @param url The address of the report
     * @param project The project the report had to belong to
     */
    private record ProbeKey(String url, @Nullable String project) {
    }

    /**
     * The answer of a recent probe, and when: a page renders the panel's badge and body together.
     *
     * @param probe What the address served
     * @param probedAt When, from {@link System#nanoTime()}
     */
    private record CachedProbe(Probe probe, long probedAt) {
    }

    /**
     * Whether continuous testing of the project runs, as far as the panel can tell.
     *
     * @param running Whether it runs
     * @param mayBeRunning Whether a report exists, but the panel cannot confirm a live process
     * @param liveUrl The address of the live report, when it runs and is served
     * @param state The report to show: the one in the report directory, else the one the live report serves
     */
    private record Liveness(boolean running, boolean mayBeRunning, @Nullable String liveUrl, @Nullable JsonNode state) {
    }

    /**
     * Whose report an address serves.
     */
    enum Served {
        /**
         * No report, or the report of another project.
         */
        NONE,
        /**
         * A report that does not name its project.
         */
        UNKNOWN_PROJECT,
        /**
         * The report of the project.
         */
        THIS_PROJECT
    }

    /**
     * What a probe of the live report found.
     *
     * @param project Whose report the address serves
     * @param state The report, when it is the project's
     */
    record Probe(Served project, @Nullable JsonNode state) {
        static final Probe NONE = new Probe(Served.NONE, null);
    }

    /**
     * Fails a read that goes beyond a limit, rather than reading a report of any size.
     */
    private static final class LimitedInputStream extends FilterInputStream {
        private long remaining;

        LimitedInputStream(InputStream in, long limit) {
            super(in);
            this.remaining = limit;
        }

        @Override
        public int read() throws IOException {
            int read = super.read();
            if (read != -1) {
                consumed(1);
            }
            return read;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            // one byte beyond the limit tells a report that ends there from a larger one
            int read = super.read(buffer, offset, (int) Math.min(length, remaining + 1));
            if (read > 0) {
                consumed(read);
            }
            return read;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(Math.min(n, remaining + 1));
            consumed(skipped);
            return skipped;
        }

        private void consumed(long bytes) throws IOException {
            remaining -= bytes;
            if (remaining < 0) {
                throw new IOException("The continuous testing report is larger than " + MAX_STATE_BYTES + " bytes");
            }
        }
    }
}
