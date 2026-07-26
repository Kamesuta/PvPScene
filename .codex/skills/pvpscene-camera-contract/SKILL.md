---
name: pvpscene-camera-contract
description: Keep PvPScene's Java runtime camera evaluator and TypeScript Web preview evaluator behaviorally identical. Use when changing CameraDirector.java, evaluator.ts, camera anchors, sampling, keyframes, interpolation, follow response, constraints, group framing, shot selection, sequence timing, or when Web and Minecraft camera output differs.
---

# PvPScene Camera Contract

Treat the Java runtime and TypeScript preview as two implementations of one deterministic evaluator.
Never fix only the visible implementation.

## Required workflow

1. Read [references/evaluator-map.md](references/evaluator-map.md).
2. Inspect both paired methods before editing either implementation.
3. Apply the same constants, evaluation order, edge cases, and state updates in both languages.
4. Add or update focused unit tests in both:
   - `src/test/java/com/kamesuta/pvpscene/highlight/camera/`
   - `tools/camera-editor/src/evaluator.test.ts`
5. Run the cross-language contract:

   ```bash
   cd tools/camera-editor
   npm run test:contract
   ```

6. If the behavior change is intentional and both implementations agree, regenerate the golden output:

   ```bash
   npm run test:contract:update
   ```

7. Inspect `src/test/resources/camera-contract/expected.json`. Reject unexplained shot boundaries, discontinuities, or large numeric changes.
8. Run the full verification:

   ```bash
   cd ../..
   mvn -q test
   cd tools/camera-editor
   npm test
   npm run build
   npm run test:e2e
   ```

## Contract rules

- Do not update the golden file to make a one-sided implementation pass.
- Preserve the evaluation order documented in the reference.
- Compare position, yaw, and pitch at every tick with absolute tolerance `1e-4`.
- Keep shared deterministic behavior inside the contract.
- Keep Bukkit collision and world ray tracing after the shared evaluator; test those separately in Java.
- Keep camera and look-at velocity as shot-local state, enforce `max-acceleration`, and feed group
  framing into the position filter as a target instead of bypassing the filter.
- Treat `CameraPoint` as an optical/lens position. Keep the AdvancedReplay player-NPC eye-to-feet
  conversion in `HighlightReplayComposer` and cover it with its Java adapter test.
- When adding a new schema field, add it to the Java loader/model, TypeScript types/editor, both evaluators, and the shared contract fixture in the same change.
