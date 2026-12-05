package com.scarasol.sona.rot;

import com.scarasol.sona.manager.RotReconciler;
import com.scarasol.sona.manager.RotReconciler.Change;
import com.scarasol.sona.manager.RotReconciler.Ingredient;
import com.scarasol.sona.manager.RotReconciler.Kind;
import com.scarasol.sona.manager.RotReconciler.Observation;
import com.scarasol.sona.manager.RotReconciler.Product;
import com.scarasol.sona.manager.RotReconciler.State;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RotReconcilerPropertyTest {
    private static final double EPSILON = 1.0E-8;

    @Test
    void productionCoreHandlesRandomOperations() {
        Random random = new Random(0x50A101L);
        for (Operation operation : Operation.values()) {
            for (int iteration = 0; iteration < 1200; iteration++) {
                Scenario scenario = generate(operation, random);
                var result = RotReconciler.resolve(scenario.before, scenario.journal, scenario.raw);
                assertEquals(scenario.expected.keySet(), result.states().keySet(), scenario::description);
                scenario.expected.forEach((location, expected) -> {
                    State actual = result.states().get(location);
                    assertEquals(expected.key(), actual.key(), scenario::description);
                    assertEquals(expected.count(), actual.count(), scenario::description);
                    assertEquals(expected.rot(), actual.rot(), EPSILON, scenario::description);
                    assertEquals(expected.time(), actual.time(), scenario::description);
                });
                if (scenario.kind != null) {
                    assertEquals(scenario.kind, result.kinds().get("food"), scenario::description);
                }
            }
        }
    }

    @Test
    void targetFirstIntermediateReversalCannotBeSealedAtFirstZeroBalance() {
        Map<Integer, State> before = Map.of(1, state(10, 0), 2, state(10, 100));
        List<Change> log = List.of(new Change(1, state(20, 0)), new Change(1, state(10, 0)),
                new Change(2, null), new Change(3, state(10, 0)));
        var result = RotReconciler.resolve(before, log, Map.of(1, state(10, 0), 3, state(10, 0)));
        assertEquals(50, result.states().get(1).rot(), EPSILON);
        assertEquals(50, result.states().get(3).rot(), EPSILON);
    }

    @Test
    void snapshotOnlyCannotRecoverInvisibleEqualCountCycle() {
        Map<Integer, State> snapshot = Map.of(1, state(10, 0), 2, state(10, 100));
        var result = RotReconciler.resolve(snapshot, List.of(), snapshot);
        assertTrue(result.updates().isEmpty());
        assertEquals(snapshot, result.states());
    }

    @Test
    void knownExternalInflowCanCoexistWithInternalTransfer() {
        Map<Integer, State> before = Map.of(1, state(10, 0), 2, state(10, 100), -100, state(5, 40));
        Map<Integer, State> after = Map.of(2, state(25, 100));
        var result = RotReconciler.resolve(before, List.of(), after);
        assertEquals(48, result.states().get(2).rot(), EPSILON);
    }

    @Test
    void unorderedObservationCannotInventPairsFromIterationOrder() {
        Random random = new Random(0xBA7C4L);
        for (int iteration = 0; iteration < 1200; iteration++) {
            List<Integer> slots = new ArrayList<>(List.of(0, 1, 2, 3));
            Collections.shuffle(slots, random);
            int first = slots.get(0), second = slots.get(1);
            int target = slots.get(2), otherTarget = slots.get(3);
            double rot = random.nextDouble() * 100;
            double otherRot = random.nextDouble() * 100;
            Map<Integer, State> before = Map.of(first, state(10, rot), second, state(10, otherRot));
            Map<Integer, State> after = Map.of(target, state(10, rot), otherTarget, state(10, otherRot));
            List<Change> changes = new ArrayList<>(List.of(new Change(first, null), new Change(second, null),
                    new Change(target, after.get(target)), new Change(otherTarget, after.get(otherTarget))));
            Collections.shuffle(changes, random);
            var result = RotReconciler.resolveObservations(before, List.of(new Observation(changes)), after, false);
            assertEquals((rot + otherRot) / 2, result.states().get(target).rot(), EPSILON);
            assertEquals((rot + otherRot) / 2, result.states().get(otherTarget).rot(), EPSILON);
            assertEquals(Kind.POOLED, result.kinds().get("food"));
        }
    }

    @Test
    void realObservationBoundariesStillResolveSeparateTransfers() {
        var result = RotReconciler.resolveObservations(
                Map.of(0, state(10, 0), 2, state(10, 100)),
                List.of(new Observation(List.of(new Change(0, null), new Change(1, state(10, 0)))),
                        new Observation(List.of(new Change(2, null), new Change(3, state(10, 100))))),
                Map.of(1, state(10, 0), 3, state(10, 100)), false);
        assertEquals(0, result.states().get(1).rot(), EPSILON);
        assertEquals(100, result.states().get(3).rot(), EPSILON);
        assertEquals(Kind.EXACT, result.kinds().get("food"));
    }

    @Test
    void cookingDoesNotLendItsConsumedIngredientToAnIndependentMove() {
        var recipe = new Product(1, new State("cooked", 1, 0, 123), null);
        Change consume = new Change(0, null, false, null, 1, null);
        State grown = new State("cooked", 11, 80, 123);
        Change cook = new Change(1, grown, false, recipe, 0, null);
        Change moveOut = new Change(2, null);
        Change moveIn = new Change(3, state(1, 0));
        Map<Integer, State> before = Map.of(0, state(1, 80), 1, new State("cooked", 10, 80, 123), 2, state(1, 20));
        Map<Integer, State> raw = Map.of(1, grown, 3, moveIn.after());
        for (List<Change> changes : List.of(List.of(cook, consume, moveOut, moveIn),
                List.of(cook, moveIn, consume, moveOut))) {
            var result = RotReconciler.resolve(before, changes, raw);
            assertEquals(state(1, 20), result.states().get(3));
            assertEquals(800.0 / 11, result.states().get(1).rot(), EPSILON);
            assertEquals(11, result.states().get(1).count());
        }
    }

    @Test
    void packingUsesSettledIngredientInsteadOfItsRawTagInEitherOrder() {
        for (String outputKey : List.of("food", "wrapped")) {
            for (boolean occupied : new boolean[]{false, true}) {
                for (boolean debitFirst : new boolean[]{false, true}) {
                    var source = new Ingredient(0, "food", 2);
                    var product = new Product(1, null, source);
                    Map<Integer, State> before = new HashMap<>(Map.of(0, state(1, 20), 1, state(1, 80)));
                    if (occupied) before.put(2, new State(outputKey, 1, 20, 100));
                    State rawOutput = new State(outputKey, occupied ? 2 : 1, 20, 100);
                    Change consume = new Change(0, state(1, 20), false, null, 1, source);
                    Change pack = new Change(2, rawOutput, false, product, 0, null);
                    var result = RotReconciler.resolve(before,
                            List.of(new Change(1, null), new Change(0, state(2, 20)),
                                    debitFirst ? consume : pack, debitFirst ? pack : consume),
                            Map.of(0, state(1, 20), 2, rawOutput));
                    assertEquals(state(1, 50), result.states().get(0));
                    assertEquals(new State(outputKey, occupied ? 2 : 1, occupied ? 35 : 50, 100),
                            result.states().get(2));
                }
            }
        }
    }

    @Test
    void debitFirstPackingRemembersTheLogicalValueOfTheLastIngredient() {
        var source = new Ingredient(0, "food", 1);
        State rawOutput = new State("wrapped", 1, 20, 100);
        var result = RotReconciler.resolve(Map.of(0, state(1, 20), 1, state(1, 80)),
                List.of(new Change(1, null), new Change(0, state(2, 20)), new Change(0, state(1, 20)),
                        new Change(3, state(1, 50)), new Change(0, null, false, null, 1, source),
                        new Change(2, rawOutput, false, new Product(1, null, source), 0, null)),
                Map.of(2, rawOutput, 3, state(1, 50)));
        assertEquals(new State("wrapped", 1, 50, 100), result.states().get(2));
        assertEquals(state(1, 50), result.states().get(3));
        assertFalse(result.states().containsKey(0));
    }

    @Test
    void explicitRewriteInTheSameBatchIsAlsoIndependentOfScanOrder() {
        Random random = new Random(0xE7F11C17L);
        Map<Integer, State> before = Map.of(0, state(10, 20), 1, state(10, 100));
        Map<Integer, State> after = Map.of(0, state(10, 45), 2, state(10, 0));
        for (int iteration = 0; iteration < 1200; iteration++) {
            List<Change> changes = new ArrayList<>(List.of(new Change(0, after.get(0), true),
                    new Change(1, null), new Change(2, after.get(2))));
            Collections.shuffle(changes, random);
            var result = RotReconciler.resolveObservations(before, List.of(new Observation(changes)), after, false);
            assertEquals(after, result.states());
            assertEquals(Kind.DEGRADED, result.kinds().get("food"));
        }
    }

    @Test
    void explicitRewriteDuringLaterTransferCannotUndoAnIndependentSettledMerge() {
        State settledRaw = new State("food", 20, 0, 140);
        State rewrite = new State("food", 10, 45, 123);
        State pendingTarget = state(12, 80);
        Map<Integer, State> before = Map.of(0, state(10, 100), 1, new State("food", 10, 0, 140),
                2, state(10, 5), 3, state(10, 20), 4, state(10, 80));
        Map<Integer, State> after = Map.of(1, settledRaw,
                2, state(8, 5), 3, rewrite, 4, pendingTarget);
        var initialTransfer = new Observation(List.of(new Change(0, null),
                new Change(1, settledRaw)));
        var pendingTransfer = new Observation(List.of(new Change(2, after.get(2))));
        var explicit = new Change(3, rewrite, true);
        var grow = new Change(4, pendingTarget);
        for (List<Change> finalBatch : List.of(List.of(explicit, grow), List.of(grow, explicit))) {
            var result = RotReconciler.resolveObservations(before,
                    List.of(initialTransfer, pendingTransfer, new Observation(finalBatch)), after, false);
            assertEquals(state(20, 50), result.states().get(1));
            assertEquals(state(20, 50), result.updates().get(1));
            assertEquals(rewrite, result.states().get(3));
            assertEquals(pendingTarget, result.states().get(4));
            assertEquals(Kind.DEGRADED, result.kinds().get("food"));
        }
    }

    @Test
    void differentTimeBaselinesAreExplicitlyDegraded() {
        var result = RotReconciler.resolve(
                Map.of(1, new State("food", 10, 20, 50), 2, state(10, 80)),
                List.of(), Map.of(2, state(20, 80)));
        assertEquals(50, result.states().get(2).rot(), EPSILON);
        assertEquals(50, result.states().get(2).time());
        assertEquals(Kind.DEGRADED, result.kinds().get("food"));
    }

    @Test
    void overflowFallbackDoesNotClaimAnExactJournal() {
        var result = RotReconciler.resolve(Map.of(1, state(10, 20)),
                List.of(), Map.of(2, state(10, 0)), true);
        assertEquals(20, result.states().get(2).rot(), EPSILON);
        assertEquals(Kind.DEGRADED, result.kinds().get("food"));
    }

    private static Scenario generate(Operation operation, Random random) {
        List<Integer> positions = new ArrayList<>();
        for (int i = 0; i < 160; i++) positions.add(i);
        Collections.shuffle(positions, random);
        int a = positions.get(0);
        int b = positions.get(1);
        int c = positions.get(2);
        int count = 8 + random.nextInt(24);
        double first = random.nextDouble() * 100;
        double second = random.nextDouble() * 100;
        Scenario s = new Scenario(operation, random);
        s.initial(a, new State("food", count, first, 100));
        switch (operation) {
            case MOVE -> s.move(a, b, count, true);
            case MERGE -> {
                s.initial(b, state(count, second));
                s.move(a, b, 1 + random.nextInt(count), true);
            }
            case SPLIT -> s.move(a, b, 1 + random.nextInt(count - 1), true);
            case DISTRIBUTE -> {
                for (int i = 1; i <= 5; i++) s.move(a, positions.get(i), 1, true);
            }
            case COLLECT -> {
                for (int i = 1; i <= 5; i++) {
                    s.initial(positions.get(i), state(1 + random.nextInt(8), random.nextDouble() * 100));
                }
                for (int i = 1; i <= 5; i++) {
                    int id = positions.get(i);
                    s.move(id, a, s.expected.get(id).count(), true);
                }
            }
            case DROP_OUTPUT -> s.move(a, -1, 1 + random.nextInt(count), true);
            case DISCARD -> {
                int remaining = random.nextInt(count);
                s.put(a, remaining == 0 ? null : state(remaining, first));
                s.expected.clear();
                s.expected.putAll(s.raw);
                s.journal.add(new Change(a, s.raw.get(a)));
                s.kind = Kind.TRANSFORMED;
            }
            case UNKNOWN_INFLOW -> {
                s.put(a, state(count + 3, second));
                s.expected.put(a, s.raw.get(a));
                s.journal.add(new Change(a, s.raw.get(a)));
                s.kind = Kind.UNKNOWN_SOURCE;
            }
            case KNOWN_INFLOW -> {
                s.initial(-10000, state(3, second));
                s.move(-10000, a, 3, false);
            }
            case SORT_POOL -> {
                s.initial(b, state(count, second));
                s.initial(positions.get(9), new State("other", 10, 93, 100));
                double average = (first + second) / 2;
                s.put(a, null);
                s.put(b, null);
                s.put(c, state(count - 1, 0));
                s.put(positions.get(3), state(count + 1, 100));
                s.expected.remove(a);
                s.expected.remove(b);
                s.expected.put(c, state(count - 1, average));
                s.expected.put(positions.get(3), state(count + 1, average));
                s.kind = Kind.POOLED;
            }
            case SWAP_KEYS -> {
                State other = new State("other", count + 1, second, 100);
                s.initial(b, other);
                s.put(a, new State("other", count + 1, 0, 100));
                s.put(b, state(count, 100));
                s.expected.put(a, other);
                s.expected.put(b, state(count, first));
                s.journal.add(new Change(a, s.raw.get(a)));
                s.journal.add(new Change(b, s.raw.get(b)));
            }
            case TRANSFORM -> {
                State product = new State("product", count, second, 100);
                s.put(a, product);
                s.expected.put(a, product);
                s.kind = Kind.TRANSFORMED;
            }
            case MERGE_SPLIT -> {
                s.initial(b, state(count, second));
                s.move(b, a, count, true);
                s.move(a, b, count, true);
            }
            case MISSING_TAIL -> {
                s.initial(b, state(count, second));
                s.move(b, a, count, true);
                s.move(a, c, count - 1, false);
            }
            case CLEAR_REFILL -> {
                s.initial(b, state(count, second));
                s.journal.add(new Change(a, null));
                s.journal.add(new Change(b, null));
                s.put(a, state(count, second));
                s.put(b, state(count, first));
                s.journal.add(new Change(a, s.raw.get(a)));
                s.journal.add(new Change(b, s.raw.get(b)));
                s.expected.put(a, state(count, (first + second) / 2));
                s.expected.put(b, state(count, (first + second) / 2));
                s.kind = Kind.POOLED;
            }
            case EXPLICIT_ROT -> {
                s.put(a, state(count, second));
                s.expected.put(a, s.raw.get(a));
                s.journal.add(new Change(a, s.raw.get(a), true));
                s.kind = Kind.DEGRADED;
            }
        }
        return s;
    }

    private static State state(int count, double rot) {
        return new State("food", count, rot, 100);
    }

    private enum Operation {
        MOVE, MERGE, SPLIT, DISTRIBUTE, COLLECT, DROP_OUTPUT, DISCARD, UNKNOWN_INFLOW,
        KNOWN_INFLOW, SORT_POOL, SWAP_KEYS, TRANSFORM, MERGE_SPLIT, MISSING_TAIL, CLEAR_REFILL, EXPLICIT_ROT
    }

    private static final class Scenario {
        final Operation operation;
        final Random random;
        final Map<Integer, State> before = new HashMap<>();
        final Map<Integer, State> raw = new HashMap<>();
        final Map<Integer, State> expected = new HashMap<>();
        final List<Change> journal = new ArrayList<>();
        Kind kind;

        Scenario(Operation operation, Random random) {
            this.operation = operation;
            this.random = random;
        }

        void initial(int id, State state) {
            before.put(id, state);
            raw.put(id, state);
            expected.put(id, state);
        }

        void put(int id, State state) {
            if (state == null) raw.remove(id);
            else raw.put(id, state);
        }

        void move(int from, int to, int count, boolean logged) {
            State source = expected.get(from);
            State target = expected.get(to);
            double mass = source.rot() * count + (target == null ? 0 : target.rot() * target.count());
            int size = count + (target == null ? 0 : target.count());
            State merged = new State(source.key(), size, mass / size, 100);
            State sourceRaw = raw.get(from);
            State targetRaw = raw.get(to);
            put(to, new State(source.key(), size, targetRaw == null ? sourceRaw.rot() : targetRaw.rot(), 100));
            put(from, source.count() == count ? null
                    : new State(source.key(), source.count() - count, sourceRaw.rot(), 100));
            expected.put(to, merged);
            if (source.count() == count) expected.remove(from);
            else expected.put(from, new State(source.key(), source.count() - count, source.rot(), 100));
            if (logged) {
                int first = random.nextBoolean() ? from : to;
                int second = first == from ? to : from;
                journal.add(new Change(first, raw.get(first)));
                journal.add(new Change(second, raw.get(second)));
                if (random.nextBoolean()) journal.add(new Change(second, raw.get(second)));
            }
        }

        String description() {
            return operation + " before=" + before + " journal=" + journal + " after=" + raw;
        }
    }
}
