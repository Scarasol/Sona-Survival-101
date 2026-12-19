package com.scarasol.sona.manager;

import com.scarasol.sona.manager.RotReconciler.Change;
import com.scarasol.sona.manager.RotReconciler.Kind;
import com.scarasol.sona.manager.RotReconciler.Observation;
import com.scarasol.sona.manager.RotReconciler.Result;
import com.scarasol.sona.manager.RotReconciler.State;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reserves proven, one-way transfers before the unordered inventory reconciler sees the residual. */
public final class RotFlowLedger {
    private RotFlowLedger() {}

    public record Move(int from, int to, int count) {
        public Move {
            if (from == to || count <= 0) throw new IllegalArgumentException("Invalid inventory transfer");
        }
    }

    public static Result resolve(Map<Integer, State> before, List<Observation> journal,
                                 Map<Integer, State> after, List<Move> moves) {
        if (moves.isEmpty()) return RotReconciler.resolveObservations(before, journal, after, false);
        Map<Integer, Long> outgoing = new HashMap<>();
        Map<Integer, List<Move>> incoming = new LinkedHashMap<>();
        for (Move move : moves) {
            outgoing.merge(move.from, (long) move.count, Long::sum);
            incoming.computeIfAbsent(move.to, ignored -> new ArrayList<>()).add(move);
        }

        // A location reused as an intermediate, a recipe input, or an explicit edit needs ordered replay.
        Set<Integer> blocked = new HashSet<>();
        Set<Integer> debited = new HashSet<>();
        Map<Integer, State> previous = new HashMap<>(before);
        for (Observation batch : journal) {
            for (Change change : batch.changes()) {
                int id = change.location();
                if (change.ingredient() != null) blocked.add(change.ingredient().location());
                if (change.product() != null && change.product().ingredient() != null) {
                    blocked.add(change.product().ingredient().location());
                }
                if (!outgoing.containsKey(id) && !incoming.containsKey(id)) continue;
                // Without a debit event identifier, reserving part of multiple withdrawals
                // could remove the wrong withdrawal from the ordered residual.
                if (outgoing.containsKey(id) && !debited.add(id)) blocked.add(id);
                State next = change.after();
                State old = previous.put(id, next);
                if (change.explicitRot() || change.replacement() || change.product() != null || change.consumed() != 0
                        || !oneWay(old, next, outgoing.containsKey(id))) blocked.add(id);
            }
        }
        outgoing.forEach((id, amount) -> {
            State start = before.get(id), end = after.get(id);
            if (incoming.containsKey(id) || !oneWay(start, end, true)
                    || amount > (long) count(start) - count(end)
                    || !java.util.Objects.equals(previous.get(id), end)) blocked.add(id);
        });

        Map<Integer, State> locked = new HashMap<>();
        Map<Integer, Integer> used = new HashMap<>();
        Set<Object> mixedTimes = new HashSet<>();
        for (var entry : incoming.entrySet()) {
            int id = entry.getKey();
            State start = before.get(id), end = after.get(id);
            if (blocked.contains(id) || !oneWay(start, end, false) || !end.equals(previous.get(id))) continue;
            long total = count(start);
            double mass = start == null ? 0 : start.rot() * start.count();
            long time = start == null ? 0 : start.time();
            boolean mixed = false, valid = true;
            for (Move move : entry.getValue()) {
                State source = before.get(move.from);
                if (blocked.contains(move.from) || source == null || !source.key().equals(end.key())) {
                    valid = false;
                    break;
                }
                mixed |= total != 0 && time != source.time();
                time = RotReconciler.earlier(time, source.time());
                total += move.count;
                mass += source.rot() * move.count;
            }
            // Never assign the observed target's rot to an unexplained part of its growth.
            if (!valid || total != end.count()) continue;
            if (mixed) mixedTimes.add(end.key());
            locked.put(id, new State(end.key(), end.count(), mass / total, time));
            for (Move move : entry.getValue()) used.merge(move.from, move.count, Integer::sum);
        }
        if (locked.isEmpty()) return RotReconciler.resolveObservations(before, journal, after, false);

        // Subtract the reserved quantities, without inventing an ordering for the remaining changes.
        Map<Integer, State> residual = new LinkedHashMap<>(before);
        Map<Integer, State> rest = new LinkedHashMap<>(after);
        locked.keySet().forEach(id -> { residual.remove(id); rest.remove(id); });
        used.forEach((id, amount) -> {
            State source = before.get(id);
            if (source.count() == amount) residual.remove(id);
            else residual.put(id, source.withCount(source.count() - amount));
        });
        List<Observation> remaining = new ArrayList<>();
        for (Observation batch : journal) {
            List<Change> changes = new ArrayList<>();
            for (Change change : batch.changes()) {
                int id = change.location();
                if (locked.containsKey(id)) continue;
                // A fully reserved debit is already reflected in the residual opening balance.
                if (used.containsKey(id) && count(change.after()) >= count(residual.get(id))) continue;
                changes.add(change);
            }
            if (!changes.isEmpty()) remaining.add(new Observation(changes));
        }
        Result other = RotReconciler.resolveObservations(residual, remaining, rest, false);
        Map<Integer, State> states = new LinkedHashMap<>(other.states());
        Map<Integer, State> updates = new LinkedHashMap<>(other.updates());
        Map<Object, Kind> kinds = new LinkedHashMap<>(other.kinds());
        locked.forEach((id, value) -> {
            states.put(id, value);
            if (!value.equals(after.get(id))) updates.put(id, value);
            kinds.merge(value.key(), mixedTimes.contains(value.key()) ? Kind.DEGRADED : Kind.EXACT,
                    RotReconciler::combine);
        });
        return new Result(Map.copyOf(updates), Map.copyOf(kinds), Map.copyOf(states));
    }

    private static int count(State value) { return value == null ? 0 : value.count(); }

    private static boolean oneWay(State old, State next, boolean debit) {
        if (debit ? count(old) <= count(next) : count(old) >= count(next)) return false;
        if (old == null || next == null) return true;
        return old.key().equals(next.key()) && old.rot() == next.rot() && old.time() == next.time();
    }
}
