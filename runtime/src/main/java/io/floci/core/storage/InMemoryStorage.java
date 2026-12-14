package io.floci.core.storage;

import org.jboss.logging.Logger;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Thread-safe in-memory storage backed by ConcurrentHashMap.
 * No persistence — data is lost on shutdown unless explicitly flushed.
 *
 * <p>A store given a seed file loads that file once, when it is loaded, and never writes it: it starts from state a
 * file-backed mode left there (a pre-provisioned image, say) and then keeps every change in memory only.
 */
public class InMemoryStorage<K, V> implements StorageBackend<K, V> {

    private static final Logger LOG = Logger.getLogger(InMemoryStorage.class);

    private volatile ConcurrentHashMap<K, V> store = new ConcurrentHashMap<>();
    private final Path seedFile;
    private final TypeReference<Map<K, V>> seedType;

    public InMemoryStorage() {
        this(null, null);
    }

    /** A store that loads {@code seedFile}, when it exists, as its starting state. */
    public InMemoryStorage(Path seedFile, TypeReference<Map<K, V>> seedType) {
        this.seedFile = seedFile;
        this.seedType = seedType;
    }

    @Override
    public synchronized void put(K key, V value) {
        store.put(key, value);
    }

    @Override
    public synchronized void apply(StorageBatch<K, V> batch) {
        if (batch.isEmpty()) {
            return;
        }
        ConcurrentHashMap<K, V> candidate = new ConcurrentHashMap<>(store);
        candidate.keySet().removeAll(Set.copyOf(batch.deletes()));
        candidate.putAll(Map.copyOf(batch.puts()));
        store = candidate;
    }

    @Override
    public Optional<V> get(K key) {
        return Optional.ofNullable(store.get(key));
    }

    @Override
    public synchronized void delete(K key) {
        store.remove(key);
    }

    @Override
    public List<V> scan(Predicate<K> keyFilter) {
        List<V> result = new ArrayList<>();
        store.forEach((k, v) -> {
            if (keyFilter.test(k)) {
                result.add(v);
            }
        });
        return result;
    }

    @Override
    public Set<K> keys() {
        return Set.copyOf(store.keySet());
    }

    @Override
    public boolean isEmpty() {
        return store.isEmpty();
    }

    @Override
    public void flush() {
        // No-op for in-memory storage
    }

    /**
     * Loads the seed file, if this store has one and it exists. A seed that cannot be read fails the load rather
     * than leaving the store empty: an emulator that silently started without its pre-provisioned state would serve
     * requests against resources that are not there. The file is left as it is.
     */
    @Override
    public synchronized void load() {
        if (seedFile == null || !Files.exists(seedFile)) {
            return;
        }
        try {
            Map<K, V> data = StorageJson.mapper().readValue(seedFile.toFile(), seedType);
            store.putAll(data);
            LOG.infov("Loaded {0} entries from {1} into memory", data.size(), seedFile);
        } catch (JacksonException e) {
            throw new StorageException("Failed to load seed file " + seedFile, e);
        }
    }

    @Override
    public synchronized void clear() {
        store.clear();
    }
}
