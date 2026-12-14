package io.floci.core.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.type.TypeReference;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link StorageSettings#memoryLoadOnStart()}: a memory store that starts from a file-backed mode's file. */
class MemoryLoadOnStartTest {

    private static final TypeReference<Map<String, String>> TYPE = new TypeReference<>() {};

    @TempDir
    Path tempDir;

    @Test
    void aMemoryStoreLoadsThePersistentFormatFixtureAndNeverWritesIt() throws IOException {
        Path seed = tempDir.resolve("scoped-records.json");
        byte[] baked;
        try (InputStream fixture = getClass().getResourceAsStream("/storage/persistent/scoped-records.json")) {
            assertNotNull(fixture);
            baked = fixture.readAllBytes();
        }
        Files.write(seed, baked);

        StorageFactory factory = new StorageFactory(loadOnStart(TestStorageSettings.of("memory", tempDir)));
        try {
            StorageBackend<String, String> store = factory.create("svc", "scoped-records.json", TYPE);
            // Callers that skip defensive copies for memory stores should still do so.
            assertInstanceOf(InMemoryStorage.class, store);
            assertEquals("default account", store.get("000000000000/account-record").orElseThrow());
            assertEquals("default Region", store.get("000000000000/us-east-1/regional").orElseThrow());
            assertEquals("written before accounts", store.get("legacy-record").orElseThrow());
            store.put("message", "runtime");
            store.delete("legacy-record");
            store.flush();
        } finally {
            factory.shutdownAll();
        }

        assertArrayEquals(baked, Files.readAllBytes(seed));
    }

    @Test
    void withoutLoadOnStartAMemoryStoreStartsEmpty() throws IOException {
        Files.writeString(tempDir.resolve("svc.json"), "{\"queue\":\"baked\"}");

        StorageFactory factory = new StorageFactory(TestStorageSettings.of("memory", tempDir));
        try {
            assertTrue(factory.create("svc", "svc.json", TYPE).isEmpty());
        } finally {
            factory.shutdownAll();
        }
    }

    @Test
    void aMissingFileStartsEmpty() {
        StorageFactory factory = new StorageFactory(loadOnStart(TestStorageSettings.of("memory", tempDir)));
        try {
            assertTrue(factory.create("svc", "svc.json", TYPE).isEmpty());
        } finally {
            factory.shutdownAll();
        }
    }

    @Test
    void anUnreadableFileFailsTheLoadAndIsLeftInPlace() throws IOException {
        Files.writeString(tempDir.resolve("svc.json"), "not json");

        StorageFactory factory = new StorageFactory(loadOnStart(TestStorageSettings.of("memory", tempDir)));
        try {
            assertThrows(StorageException.class, () -> factory.create("svc", "svc.json", TYPE));
        } finally {
            factory.shutdownAll();
        }
        assertEquals("not json", Files.readString(tempDir.resolve("svc.json")));
    }

    private static StorageSettings loadOnStart(StorageSettings settings) {
        return new StorageSettings() {
            @Override
            public String persistentPath() {
                return settings.persistentPath();
            }

            @Override
            public String mode() {
                return settings.mode();
            }

            @Override
            public long walCompactionIntervalMs() {
                return settings.walCompactionIntervalMs();
            }

            @Override
            public WalDialect walDialect() {
                return settings.walDialect();
            }

            @Override
            public String configPrefix() {
                return settings.configPrefix();
            }

            @Override
            public boolean memoryLoadOnStart() {
                return true;
            }
        };
    }
}
