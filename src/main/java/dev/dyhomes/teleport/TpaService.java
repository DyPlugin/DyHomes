package dev.dyhomes.teleport;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Open /tpa and /tpahere requests. Each player has at most one outgoing request; a target can have several
 * incoming ones, newest last. Requests expire after a configured time and are dropped when either player leaves.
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

    private final Map<UUID, Request> outgoing = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> disabled = new ConcurrentHashMap<>();

    public synchronized SendResult send(UUID sender, String senderName, UUID target, String targetName, Direction direction,
                                        long lifetimeMillis, long now) {
        if (sender.equals(target)) return SendResult.SELF;
        if (disabled.getOrDefault(target, false)) return SendResult.TARGET_DISABLED;
        Request previous = outgoing.put(sender, new Request(sender, senderName, target, targetName, direction, now + lifetimeMillis));
        return previous != null && !previous.expired(now) ? SendResult.REPLACED : SendResult.SENT;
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
        if (chosen != null) outgoing.remove(chosen.sender(), chosen);
        return chosen;
    }

    /** Withdraws the sender's own request; returns it, or null when there was none. */
    public synchronized Request cancel(UUID sender, long now) {
        Request request = outgoing.remove(sender);
        return request == null || request.expired(now) ? null : request;
    }

    /** Drops every request the player sent or received, for example when they leave. */
    public synchronized void forget(UUID player) {
        outgoing.remove(player);
        outgoing.values().removeIf(request -> request.target().equals(player));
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
    }
}
