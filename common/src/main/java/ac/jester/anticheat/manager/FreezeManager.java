package ac.jester.anticheat.manager;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class FreezeManager {
    private final AtomicLong nextToken = new AtomicLong(1L);
    private final Map<UUID, UUID> frozenPlayers = new ConcurrentHashMap<>();
    private final Map<UUID, Long> freezeTokens = new ConcurrentHashMap<>();

    public boolean freeze(UUID target, UUID frozenBy) {
        if (frozenPlayers.containsKey(target)) return false;
        frozenPlayers.put(target, frozenBy != null ? frozenBy : target);
        freezeTokens.put(target, nextToken.getAndIncrement());
        return true;
    }

    public boolean unfreeze(UUID target) {
        freezeTokens.remove(target);
        return frozenPlayers.remove(target) != null;
    }

    public boolean isFrozen(UUID target) {
        return frozenPlayers.containsKey(target);
    }

    public long getFreezeToken(UUID target) {
        return freezeTokens.getOrDefault(target, 0L);
    }

    public UUID getFrozenBy(UUID target) {
        UUID by = frozenPlayers.get(target);
        return (by != null && !by.equals(target)) ? by : null;
    }

    public Set<UUID> getFrozenPlayers() {
        return Collections.unmodifiableSet(frozenPlayers.keySet());
    }

    public void removeAll() {
        frozenPlayers.clear();
        freezeTokens.clear();
    }
}
