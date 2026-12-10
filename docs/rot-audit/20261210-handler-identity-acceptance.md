# Handler identity: dispatch and acceptance

- Production checkpoint: `bde5b721010ce03fffa449bf5c8f3208b7c31885`. GitHub `refs/heads/1.20.1` was read back after the push. The checkpoint contains only `src/main` changes; the local camouflage test, recordings and other untracked files were excluded.
- Experiment: `codex/rot-handler-identity`, same checkout, no experimental push. Sole implementer/tester: 6.2 Sol high (`handler`).
- Acceptance: retain the original item capability handler, preserve concrete casts and `instanceof`, and observe custom inventory operations without per-mod rules. Verify that simulation, nested calls and settlement retain their prior behavior, including persistent writes to inventories that return copies.
- Check actual Forge loading and distinguish the production artifact, isolated tests, upstream mod versions, and any untested addon combinations. Removing a wrapper alone does not count as a successful migration.
- Execution evidence: [Sol's work log and rebuild instructions](20261210-handler-identity-sol.md).

## Decision

Accepted as a reproducible, opt-in, two-JAR experiment; not approved as a replacement for the single-JAR release. The normal build remains on the GitHub baseline. Keep the experiment patch, early service source and real ToolBelt probe on the local experiment branch.

- The first iteration observed unrelated instances. The accepted revision keeps the provider's original optional and handler, registers instances on resolution using weak identity references, and restricts nested participation to the duration of an observed call.
- Independently checked the final Forge log: all four real ToolBeltInventory method bodies were transformed; 147 required tests passed. JUnit reported 28 successful, zero failed. The final patch passes `git apply --check --ignore-space-change` on the checkpoint.
- The ToolBelt test exercised the concrete cast in inventory tick, the upgraded five-slot menu, simulated insertion, weighted settlement, save/load and extraction. The earlier six Quark failures and their fix are documented, not excluded from the suite.
- Outstanding: production SRG/client deployment, the exact Goety 2.5.61.1 addon combination, classes outside Forge scan coverage and measured cost in a full modpack. A successful service handshake is not proof of universal coverage.
