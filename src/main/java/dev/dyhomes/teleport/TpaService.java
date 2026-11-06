package dev.dyhomes.teleport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Open /tpa and /tpahere requests. Each player has at most one outgoing request, except after /tpaall, which asks
 * every player at once; a target can have several incoming ones, newest last. Requests expire after a configured
 * time and are dropped when either player leaves.
 */
public class TpaService {

    /** TO: the sender goes to the target (/tpa). HERE: the target comes to the sender (/tpahere). */
    public enum Direction { TO, HERE }

    public record Request(UUID sender, String senderName, UUID target, String targetName, Direction direction, long expiresAt) {
        public boolean expired(long now) {
            return now > expiresAt;
        }

        /** The player who will be teleported once the request is accepted. */
        public UUID mover() {
            return direction == Direction.TO ? sender : target;
        }

        /** The player whose position is the destination. */
        public UUID anchor() {
            return direction == Direction.TO ? target : sender;
        }
    }

    public enum SendResult { SENT, REPLACED, SELF, TARGET_DISABLED }

    private record Key(UUID sender, UUID target) {
    }

    private final Map<Key, Request> outgoing = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> disabled = new ConcurrentHashMap<>();
    /** When each player last sent a request, for tpa.request-cooldown. */
    private final Map<UUID, Long> lastSent = new ConcurrentHashMap<>();

    public synchronized SendResult send(UUID sender, String senderName, UUID target, String targetName, Direction direction,
                                        long lifetimeMillis, long now) {
        if (sender.equals(target)) return SendResult.SELF;
        if (disabled.getOrDefault(target, false)) return SendResult.TARGET_DISABLED;
        boolean replaced = removeFrom(sender, now);
        outgoing.put(new Key(sender, target), new Request(sender, senderName, target, targetName, direction, now + lifetimeMillis));
        lastSent.put(sender, now);
        return replaced ? SendResult.REPLACED : SendResult.SENT;
    }

    /**
     * /tpaall: replaces the sender's requests with a /tpahere request to each given player who accepts requests.
     * Returns the players who were asked.
     */
    public synchronized List<UUID> sendAll(UUID sender, String senderName, Map<UUID, String> targets, long lifetimeMillis, long now) {
        removeFrom(sender, now);
        List<UUID> asked = new ArrayList<>();
        targets.forEach((target, targetName) -> {
            if (target.equals(sender) || disabled.getOrDefault(target, false)) return;
            outgoing.put(new Key(sender, target), new Request(sender, senderName, target, targetName, Direction.HERE, now + lifetimeMillis));
            asked.add(target);
        });
        if (!asked.isEmpty()) lastSent.put(sender, now);
        return asked;
    }

    /** Milliseconds until the sender may send another request under tpa.request-cooldown; 0 when they may now. */
    public long cooldownRemaining(UUID sender, long cooldownMillis, long now) {
        if (cooldownMillis <= 0) return 0L;
        Long last = lastSent.get(sender);
        return last == null ? 0L : Math.max(0L, last + cooldownMillis - now);
    }

    /** Removes the sender's requests; true when one of them was still open. */
    private boolean removeFrom(UUID sender, long now) {
        boolean open = false;
        for (var iterator = outgoing.values().iterator(); iterator.hasNext(); ) {
            Request request = iterator.next();
            if (!request.sender().equals(sender)) continue;
            open |= !request.expired(now);
            iterator.remove();
        }
        return open;
    }

    /** Open requests sent to the target, oldest first. */
    public synchronized List<Request> incoming(UUID target, long now) {
        List<Request> result = new ArrayList<>();
        outgoing.values().removeIf(request -> request.expired(now));
        for (Request request : outgoing.values()) if (request.target().equals(target)) result.add(request);
        result.sort((a, b) -> Long.compare(a.expiresAt(), b.expiresAt()));
        return result;
    }

    /**
     * Removes and returns the request to answer: the one from {@code senderName} when given (case-insensitive),
     * otherwise the newest. Null when there is none.
     */
    public synchronized Request take(UUID target, String senderName, long now) {
        List<Request> open = incoming(target, now);
        if (open.isEmpty()) return null;
        Request chosen = null;
        if (senderName == null) chosen = open.get(open.size() - 1);
        else for (Request request : open) if (request.senderName().equalsIgnoreCase(senderName)) chosen = request;
        if (chosen != null) outgoing.remove(new Key(chosen.sender(), chosen.target()), chosen);
        return chosen;
    }

    /** Withdraws the sender's own open requests (several after /tpaall); empty when there were none. */
    public synchronized List<Request> cancel(UUID sender, long now) {
        List<Request> open = new ArrayList<>();
        for (var iterator = outgoing.values().iterator(); iterator.hasNext(); ) {
            Request request = iterator.next();
            if (!request.sender().equals(sender)) continue;
            if (!request.expired(now)) open.add(request);
            iterator.remove();
        }
        return open;
    }

    /** Drops every request the player sent or received, for example when they leave. */
    public synchronized void forget(UUID player) {
        outgoing.values().removeIf(request -> request.sender().equals(player) || request.target().equals(player));
        // lastSent is kept, so leaving and joining again does not skip tpa.request-cooldown.
    }

    /** Turns incoming requests off or on for a player; returns the new state (true = accepting). */
    public boolean toggle(UUID player) {
        boolean nowDisabled = !disabled.getOrDefault(player, false);
        if (nowDisabled) disabled.put(player, true);
        else disabled.remove(player);
        return !nowDisabled;
    }

    public void setAccepting(UUID player, boolean accepting) {
        if (accepting) disabled.remove(player);
        else disabled.put(player, true);
    }

    public boolean accepting(UUID player) {
        return !disabled.getOrDefault(player, false);
    }

    public synchronized void clear() {
        outgoing.clear();
        lastSent.clear();
    }
}
