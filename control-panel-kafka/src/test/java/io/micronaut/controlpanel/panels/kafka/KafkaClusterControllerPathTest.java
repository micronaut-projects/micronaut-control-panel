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
package io.micronaut.controlpanel.panels.kafka;

import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Property;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpStatus;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.apache.kafka.clients.admin.AdminClient;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Names with a slash, which the UI sends encoded, reach the service decoded.
 */
@MicronautTest
@Property(name = "spec.name", value = "KafkaClusterControllerPathTest")
@Property(name = "kafka.bootstrap.servers", value = "localhost:1")
@Property(name = "kafka.health.enabled", value = "false")
final class KafkaClusterControllerPathTest {

    @Inject
    EmbeddedServer server;

    @Inject
    KafkaClusterService service;

    @Test
    void aConsumerGroupWithASlashReachesTheService() throws Exception {
        when(service.consumerGroup(any())).thenReturn(KafkaClusterResponse.Section.error("test"));

        assertEquals(HttpStatus.OK.getCode(), get("/consumer-groups/team%2Forders"));

        verify(service).consumerGroup("team/orders");
    }

    @Test
    void aSchemaSubjectWithASlashReachesTheService() throws Exception {
        when(service.schemaRegistrySubject(any(), anyInt())).thenReturn(KafkaClusterResponse.Section.error("test"));

        assertEquals(HttpStatus.OK.getCode(), get("/schema-registry/subjects/team%2Forders-value?version=3"));

        verify(service).schemaRegistrySubject("team/orders-value", 3);
    }

    private int get(String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            URI uri = URI.create(server.getURI() + "/control-panel" + KafkaClusterController.PATH + path);
            return client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }

    @Factory
    @Requires(property = "spec.name", value = "KafkaClusterControllerPathTest")
    static class Mocks {

        // a factory, because @MockBean cannot proxy the final class
        @Singleton
        @Replaces(KafkaClusterService.class)
        KafkaClusterService service() {
            return mock(KafkaClusterService.class);
        }

        @Singleton
        @Replaces(AdminClient.class)
        AdminClient adminClient() {
            return mock(AdminClient.class);
        }
    }
}
