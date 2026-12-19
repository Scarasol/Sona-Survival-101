package com.scarasol.sona.rot;

import com.scarasol.sona.manager.RotFlowLedger;
import com.scarasol.sona.manager.RotFlowLedger.Move;
import com.scarasol.sona.manager.RotReconciler;
import com.scarasol.sona.manager.RotReconciler.Change;
import com.scarasol.sona.manager.RotReconciler.Kind;
import com.scarasol.sona.manager.RotReconciler.Observation;
import com.scarasol.sona.manager.RotReconciler.State;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RotFlowLedgerTest {
    private static State food(int count, int rot) { return new State("food", count, rot, 10); }
    private static Observation batch(Change... changes) { return new Observation(List.of(changes)); }

    @Test
    void onlyProvenTransfersSeparateOtherwiseAmbiguousGroups() {
        var before = Map.of(0, food(2, 80), 1, food(2, 20));
        var after = Map.of(2, food(2, 0), 3, food(2, 0));
        var debit = batch(new Change(0, null), new Change(1, null));
        var credit = batch(new Change(2, after.get(2)), new Change(3, after.get(3)));
        for (var log : List.of(List.of(debit, credit), List.of(credit, debit))) {
            var unpaired = RotFlowLedger.resolve(before, log, after, List.of());
            assertEquals(Map.of(2, food(2, 50), 3, food(2, 50)), unpaired.states());
            assertEquals(Kind.POOLED, unpaired.kinds().get("food"));
            var paired = RotFlowLedger.resolve(before, log, after, List.of(new Move(0, 2, 2), new Move(1, 3, 2)));
            assertEquals(Map.of(2, food(2, 80), 3, food(2, 20)), paired.states());
            assertEquals(Kind.EXACT, paired.kinds().get("food"));
            assertEquals(unpaired, RotFlowLedger.resolve(before, log, after, List.of(new Move(0, 2, 1))));
            assertEquals(unpaired, RotFlowLedger.resolve(before, log, after,
                    List.of(new Move(0, 2, 2), new Move(0, 3, 2))));
        }
    }

    @Test
    void residualReceivesOnlyUnusedMass() {
        var before = Map.of(0, food(5, 80), 1, food(2, 20), 2, food(2, 0));
        var after = Map.of(0, food(1, 80), 2, food(4, 0), 3, food(4, 0));
        var log = List.of(batch(new Change(0, after.get(0)), new Change(1, null),
                new Change(2, after.get(2)), new Change(3, after.get(3))));
        var result = RotFlowLedger.resolve(before, log, after, List.of(new Move(0, 2, 2)));
        assertEquals(Map.of(0, food(1, 80), 2, food(4, 40), 3, food(4, 50)), result.states());
    }

    @Test
    void externalSourceKeepsEarlierTimeAndCannotFundUnrelatedGrowth() {
        var before = Map.of(-1, new State("food", 2, 20, 5), 0, food(2, 80));
        var after = Map.of(0, food(4, 80), 1, food(2, 90));
        var log = List.of(batch(new Change(-1, null), new Change(0, after.get(0)), new Change(1, after.get(1))));
        var result = RotFlowLedger.resolve(before, log, after, List.of(new Move(-1, 0, 2)));
        assertEquals(Map.of(0, new State("food", 4, 50, 5)), result.updates());
        assertEquals(food(2, 90), result.states().get(1));
        assertEquals(Kind.DEGRADED, result.kinds().get("food"));
    }

    @Test
    void uncertainSequencesUseOrderedReplay() {
        var before = Map.of(0, food(2, 80), 1, food(2, 20));
        var after = Map.of(2, food(2, 0), 3, food(2, 0));
        var tail = batch(new Change(1, null), new Change(2, after.get(2)), new Change(3, after.get(3)));
        for (var log : List.of(
                List.of(batch(new Change(0, null, true)), tail),
                List.of(batch(new Change(0, food(1, 80))), batch(new Change(0, null)), tail),
                List.of(batch(new Change(0, food(3, 80))), batch(new Change(0, null)), tail),
                List.of(batch(new Change(0, null, false, null, 1, null)), tail))) {
            assertEquals(RotReconciler.resolveObservations(before, log, after, false),
                    RotFlowLedger.resolve(before, log, after, List.of(new Move(0, 2, 2))));
        }
    }
}
