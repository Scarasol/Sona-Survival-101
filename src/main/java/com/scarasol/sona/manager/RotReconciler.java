package com.scarasol.sona.manager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure inventory accounting. Keys and locations belong to the observation
 * window; this class never reads or writes a live inventory.
 */
public final class RotReconciler {
    private RotReconciler() {
    }

    public enum Kind {
        EXACT, POOLED, UNKNOWN_SOURCE, TRANSFORMED, UNCHANGED, DEGRADED
    }

    public record State(Object key, int count, double rot, long time) {
        public State {
            Objects.requireNonNull(key);
            if (count <= 0 || !Double.isFinite(rot)) {
                throw new IllegalArgumentException("Invalid rot state");
            }
        }

        State withCount(int count) {
            return new State(key, count, rot, time);
        }
    }

    public record Ingredient(int location, Object key, int count) {
    }

    public record Product(int count, State recipe, Ingredient ingredient) {
    }

    public record Change(int location, State after, boolean explicitRot, Product product, int consumed,
                         Ingredient ingredient, boolean replacement) {
        public Change(int location, State after, boolean explicitRot, Product product, int consumed,
                      Ingredient ingredient) {
            this(location, after, explicitRot, product, consumed, ingredient, false);
        }

        public Change(int location, State after, boolean explicitRot) {
            this(location, after, explicitRot, null, 0, null);
        }

        public Change(int location, State after) {
            this(location, after, false);
        }
    }

    public record Observation(List<Change> changes) {
        public Observation {
            changes = List.copyOf(changes);
        }
    }

    public record Result(Map<Integer, State> updates, Map<Object, Kind> kinds,
                         Map<Integer, State> states) {
    }

    public static Result resolve(Map<Integer, State> before, List<Change> journal,
                                 Map<Integer, State> after) {
        return resolve(before, journal, after, false);
    }

    public static Result resolve(Map<Integer, State> before, List<Change> journal,
                                 Map<Integer, State> after, boolean degraded) {
        return resolveObservations(before, journal.stream().map(change -> new Observation(List.of(change))).toList(),
                after, degraded);
    }

    public static Result resolveObservations(Map<Integer, State> before, List<Observation> journal,
                                             Map<Integer, State> after, boolean degraded) {
        Map<Integer, State> raw = new HashMap<>(before);
        Map<Integer, State> logical = new HashMap<>(before);
        Map<Object, Segment> pending = new LinkedHashMap<>();
        Map<Object, Kind> kinds = new LinkedHashMap<>();
        Map<Ingredient, State> ingredients = new IdentityHashMap<>(0);
        for (Observation observation : journal) {
            observeBatch(observation.changes(), raw, logical, pending, kinds, ingredients);
            var segments = pending.values().iterator();
            while (segments.hasNext()) {
                Segment segment = segments.next();
                if (segment.balance == 0 && !segment.reversed
                        && segment.explicitLocations.isEmpty() && segment.hasUniqueAllocation(raw)) {
                    settle(segment, raw, logical, kinds);
                    segments.remove();
                }
            }
        }

        // The final scan is one unordered observation, not an invented event order.
        Set<Integer> tail = new LinkedHashSet<>(raw.keySet());
        tail.addAll(after.keySet());
        List<Change> finalChanges = new ArrayList<>();
        for (int location : tail) {
            finalChanges.add(new Change(location, after.get(location)));
        }
        observeBatch(finalChanges, raw, logical, pending, kinds, ingredients);
        for (Segment segment : pending.values()) {
            settle(segment, raw, logical, kinds);
        }

        Map<Integer, State> updates = new LinkedHashMap<>();
        after.forEach((location, observed) -> {
            State resolved = logical.get(location);
            if (resolved != null && resolved.key().equals(observed.key())
                    && resolved.count() == observed.count()
                    && (Double.compare(resolved.rot(), observed.rot()) != 0
                    || resolved.time() != observed.time())) {
                updates.put(location, resolved);
            }
        });
        logical.entrySet().removeIf(e -> !after.containsKey(e.getKey())
                || !after.get(e.getKey()).key().equals(e.getValue().key()));
        if (degraded) kinds.replaceAll((key, kind) -> Kind.DEGRADED);
        return new Result(Map.copyOf(updates), Map.copyOf(kinds), Map.copyOf(logical));
    }

    private static void observeBatch(List<Change> changes, Map<Integer, State> raw,
                                     Map<Integer, State> logical, Map<Object, Segment> pending,
                                     Map<Object, Kind> kinds, Map<Ingredient, State> ingredients) {
        Set<Object> changing = new HashSet<>();
        for (Change change : changes) {
            State old = raw.get(change.location()), next = change.after();
            boolean sameShape = old != null && next != null && old.key().equals(next.key())
                    && old.count() == next.count();
            if (!sameShape) {
                if (old != null) changing.add(old.key());
                if (next != null) changing.add(next.key());
            }
        }
        for (Change change : changes) {
            State old = raw.get(change.location()), next = change.after();
            if (old != null && next != null && old.key().equals(next.key()) && old.count() == next.count()
                    && changing.contains(next.key()) && !change.replacement()
                    && (change.explicitRot() || old.rot() != next.rot() || old.time() != next.time())) {
                pending.computeIfAbsent(next.key(), key -> new Segment(key, logical))
                        .explicitLocations.add(change.location());
            }
        }
        for (Change change : changes) observe(change, raw, logical, pending, kinds, ingredients);
    }

    private static void observe(Change change, Map<Integer, State> raw,
                                Map<Integer, State> logical, Map<Object, Segment> pending,
                                Map<Object, Kind> kinds, Map<Ingredient, State> ingredients) {
        int location = change.location();
        State old = raw.get(location);
        State next = change.after();
        // Distinguish an ambiguous debit already seen from a debit that hasn't happened yet.
        if (change.ingredient() != null && change.consumed() > 0) ingredients.put(change.ingredient(), null);
        if (Objects.equals(old, next) && !change.explicitRot()) return;
        if (observeProcessing(change, old, next, raw, logical, pending, kinds, ingredients)) return;
        boolean sameShape = old != null && next != null && old.key().equals(next.key())
                && old.count() == next.count();
        if (sameShape && (change.explicitRot()
                || Double.compare(old.rot(), next.rot()) != 0 || old.time() != next.time())) {
            Segment segment = pending.get(next.key());
            if (segment != null) segment.explicitLocations.add(location);
            else {
                logical.put(location, next);
                kinds.putIfAbsent(next.key(), Kind.DEGRADED);
            }
            raw.put(location, next);
            return;
        }
        Set<Object> affected = new LinkedHashSet<>();
        if (old != null) affected.add(old.key());
        if (next != null) affected.add(next.key());
        boolean rewrittenWhileShrinking = old != null && next != null && old.key().equals(next.key())
                && next.count() < old.count()
                && (Double.compare(old.rot(), next.rot()) != 0 || old.time() != next.time());
        for (Object key : affected) {
            Segment segment = pending.computeIfAbsent(key, k -> new Segment(k, logical));
            segment.observe(location, matching(old, key), matching(next, key));
            // An unresolved processing slot must not lend its recipe input to another transfer.
            if (change.explicitRot() || change.replacement() || rewrittenWhileShrinking
                    || change.product() != null || change.consumed() > 0) {
                segment.explicitLocations.add(location);
            }
        }
        put(raw, location, next);
    }

    private static boolean observeProcessing(Change change, State old, State next, Map<Integer, State> raw,
                                             Map<Integer, State> logical, Map<Object, Segment> pending,
                                             Map<Object, Kind> kinds, Map<Ingredient, State> ingredients) {
        Product product = change.product();
        int consumed = change.consumed();
        if ((!change.replacement() && product == null && consumed == 0) || change.explicitRot()
                || (old != null && next != null && !old.key().equals(next.key()))) return false;
        int previous = old == null ? 0 : old.count();
        int current = next == null ? 0 : next.count();
        if (change.replacement() ? old == null || next == null || product != null || consumed != 0
                : product != null ? next == null || current - previous != product.count()
                : consumed <= 0 || previous - current != consumed) return false;

        int location = change.location();
        Object key = next == null ? old.key() : next.key();
        Segment segment = pending.get(key);
        State retained = logical.get(location);
        // Leave unresolved movements at this slot degraded rather than guessing its prior rot.
        if (segment != null && (segment.touched.contains(location) || segment.explicitLocations.contains(location))) {
            return false;
        }
        if (previous == 0 ? retained != null
                : retained == null || retained.count() != previous || !retained.key().equals(key)) return false;

        State resolved;
        if (change.replacement()) {
            resolved = next;
            kinds.putIfAbsent(key, Kind.TRANSFORMED);
        } else if (product == null) {
            Ingredient ingredient = change.ingredient();
            if (ingredient != null && ingredient.location() == location && matches(ingredient, retained)) {
                ingredients.put(ingredient, retained);
            }
            resolved = current == 0 ? null : retained.withCount(current);
            kinds.putIfAbsent(key, Kind.TRANSFORMED);
        } else {
            Ingredient ingredient = product.ingredient();
            if (ingredient != null && ingredient.location() == location) return false;
            State source = ingredient == null ? product.recipe() : ingredientState(ingredient, logical, pending, ingredients);
            if (source == null) return false;
            resolved = retained == null ? new State(key, current, source.rot(), source.time()) : new State(key, current,
                    (previous * retained.rot() + product.count() * source.rot()) / current,
                    earlier(retained.time(), source.time()));
            kinds.merge(key, Kind.EXACT, RotReconciler::combine);
        }
        put(raw, location, next);
        put(logical, location, resolved);
        if (segment != null) {
            // This slot was not part of the unresolved movement. Advance only its baseline.
            put(segment.start, location, resolved);
            if (resolved == null) segment.minimum.remove(location);
            else segment.minimum.put(location, resolved.count());
        }
        return true;
    }

    private static State ingredientState(Ingredient ingredient, Map<Integer, State> logical,
                                         Map<Object, Segment> pending, Map<Ingredient, State> ingredients) {
        // Empty outputs are stored after consumption; occupied outputs can grow before it.
        if (ingredients.containsKey(ingredient)) return ingredients.get(ingredient);
        Segment segment = pending.get(ingredient.key());
        int location = ingredient.location();
        if (segment != null && (segment.touched.contains(location) || segment.explicitLocations.contains(location))) {
            return null;
        }
        State state = logical.get(location);
        return matches(ingredient, state) ? state : null;
    }

    private static boolean matches(Ingredient ingredient, State state) {
        return state != null && state.count() == ingredient.count() && state.key().equals(ingredient.key());
    }

    private static void settle(Segment segment, Map<Integer, State> raw,
                               Map<Integer, State> logical, Map<Object, Kind> kinds) {
        List<Portion> sources = new ArrayList<>();
        List<Target> targets = new ArrayList<>();
        Set<Integer> locations = new LinkedHashSet<>(segment.start.keySet());
        raw.forEach((location, state) -> {
            if (state.key().equals(segment.key)) locations.add(location);
        });
        Map<Integer, State> finalStates = new HashMap<>();
        for (int location : locations) {
            State initial = segment.start.get(location);
            State current = matching(raw.get(location), segment.key);
            int retained = segment.retained(location, initial, current);
            if (initial != null && initial.count() > retained) {
                sources.add(new Portion(initial.count() - retained, initial.rot(), initial.time()));
            }
            if (current != null) {
                State value = initial != null && !segment.touched.contains(location)
                        ? initial.withCount(current.count()) : current;
                if (initial != null && current.count() == retained) {
                    value = initial.withCount(current.count());
                }
                finalStates.put(location, value);
                if (current.count() > retained) {
                    targets.add(new Target(location, current, retained, initial));
                }
            }
        }
        long sourceCount = sources.stream().mapToLong(Portion::count).sum();
        long targetCount = targets.stream().mapToLong(Target::incoming).sum();
        boolean explicit = !segment.explicitLocations.isEmpty();
        Kind kind;
        if (explicit || targetCount > sourceCount) {
            kind = explicit ? Kind.DEGRADED : Kind.UNKNOWN_SOURCE;
            raw.forEach((location, state) -> {
                if (state.key().equals(segment.key)
                        && (segment.touched.contains(location) || segment.explicitLocations.contains(location))) {
                    finalStates.put(location, state);
                }
            });
        } else if (targetCount == 0 || sourceCount == 0) {
            kind = sourceCount > 0 ? Kind.TRANSFORMED : Kind.UNCHANGED;
        } else {
            double mass = sources.stream().mapToDouble(p -> p.count() * p.rot()).sum();
            double incomingRot = mass / sourceCount;
            long time = 0;
            for (Portion source : sources) time = earlier(time, source.time());
            boolean homogeneous = sources.stream().allMatch(p ->
                    Double.compare(p.rot(), sources.get(0).rot()) == 0
                            && p.time() == sources.get(0).time());
            kind = sources.size() == 1 || homogeneous
                    || (targets.size() == 1 && sourceCount == targetCount)
                    ? Kind.EXACT : Kind.POOLED;
            long baseline = sources.get(0).time();
            if (sources.stream().anyMatch(p -> p.time() != baseline)
                    || targets.stream().anyMatch(t -> t.retained > 0 && t.initial.time() != baseline)) {
                kind = Kind.DEGRADED;
            }
            for (Target target : targets) {
                double retainedMass = target.retained == 0 ? 0
                        : target.retained * target.initial.rot();
                double rot = (retainedMass + target.incoming() * incomingRot) / target.state.count();
                long mergedTime = target.retained == 0 ? time : earlier(target.initial.time(), time);
                finalStates.put(target.location,
                        new State(segment.key, target.state.count(), rot, mergedTime));
            }
        }
        logical.entrySet().removeIf(e -> e.getValue().key().equals(segment.key));
        logical.putAll(finalStates);
        kinds.merge(segment.key, kind, RotReconciler::combine);
    }

    static Kind combine(Kind first, Kind second) {
        if (first == Kind.DEGRADED || second == Kind.DEGRADED) return Kind.DEGRADED;
        if (first == Kind.UNKNOWN_SOURCE || second == Kind.UNKNOWN_SOURCE) return Kind.UNKNOWN_SOURCE;
        if (first == Kind.POOLED || second == Kind.POOLED) return Kind.POOLED;
        return second == Kind.UNCHANGED ? first : second;
    }

    private static State matching(State state, Object key) {
        return state != null && state.key().equals(key) ? state : null;
    }

    private static void put(Map<Integer, State> states, int location, State state) {
        if (state == null) states.remove(location);
        else states.put(location, state);
    }

    static long earlier(long first, long second) {
        return first <= 0 ? Math.max(0, second) : second <= 0 ? first : Math.min(first, second);
    }

    private record Portion(int count, double rot, long time) {
    }

    private record Target(int location, State state, int retained, State initial) {
        int incoming() {
            return state.count() - retained;
        }
    }

    private static final class Segment {
        final Object key;
        final Map<Integer, State> start = new HashMap<>();
        final Map<Integer, Integer> minimum = new HashMap<>();
        final Map<Integer, Integer> directions = new HashMap<>();
        final Set<Integer> touched = new HashSet<>();
        final Set<Integer> explicitLocations = new HashSet<>();
        final Set<Integer> grew = new HashSet<>();
        final Set<Integer> mixedThenDrained = new HashSet<>();
        long balance;
        boolean reversed;

        Segment(Object key, Map<Integer, State> logical) {
            this.key = key;
            logical.forEach((location, state) -> {
                if (state.key().equals(key)) {
                    start.put(location, state);
                    minimum.put(location, state.count());
                }
            });
        }

        void observe(int location, State old, State next) {
            int previous = old == null ? 0 : old.count();
            int current = next == null ? 0 : next.count();
            int delta = current - previous;
            if (delta == 0) return;
            touched.add(location);
            minimum.merge(location, Math.min(previous, current), Math::min);
            int direction = Integer.signum(delta);
            Integer prior = directions.put(location, direction);
            if (prior != null && prior != direction) reversed = true;
            if (delta > 0) grew.add(location);
            if (delta < 0 && grew.contains(location)) mixedThenDrained.add(location);
            balance += delta;
        }

        int retained(int location, State initial, State current) {
            if (initial == null || current == null || mixedThenDrained.contains(location)) return 0;
            return Math.min(Math.min(initial.count(), current.count()),
                    minimum.getOrDefault(location, initial.count()));
        }

        boolean hasUniqueAllocation(Map<Integer, State> raw) {
            int sources = 0;
            int targets = 0;
            for (int location : touched) {
                State initial = start.get(location);
                State current = matching(raw.get(location), key);
                int retained = retained(location, initial, current);
                if (initial != null && initial.count() > retained) sources++;
                if (current != null && current.count() > retained) targets++;
            }
            return sources > 0 && targets > 0 && (sources == 1 || targets == 1);
        }
    }
}
