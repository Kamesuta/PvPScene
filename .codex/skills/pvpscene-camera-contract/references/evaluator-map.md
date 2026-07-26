# Evaluator correspondence

## Paired files

| Responsibility | Java | TypeScript |
|---|---|---|
| Complete evaluator | `CameraDirector.java` | `evaluator.ts` |
| Definition model | `CameraDefinition.java` | `types.ts` |
| YAML parsing | `CameraDefinitionLoader.java` | `js-yaml` plus editor validation |
| Java contract | `CameraContractTest.java` | `camera-contract.test.ts` |
| Shared input/output | `src/test/resources/camera-contract/` | Same files |
| Runtime output adapter | `HighlightReplayComposer.java` | No conversion; Three.js uses lens coordinates |

## Method mapping

| Behavior | Java method | TypeScript function |
|---|---|---|
| Scene classification | `classify` | `classify` |
| Candidate selection | `select` | `candidateId` |
| Shot boundaries | `boundaries`, `proportional` | `evaluateSequence`, `proportional` |
| Sampling tick | `sampleTick` | `samplingTick` |
| Role/anchor lookup | `subjects`, `anchor`, `at` | `rolePlayers`, `anchor`, `sample` |
| Fight-relative basis | `basis`, `sideFor` | `fightBasis`, `sideFor` |
| Keyframe interpolation | `keyframe` | `interpolateFrames` |
| Follow filter | `follow` | `follow` |
| Subject-distance constraint | `constrainDistance` | `constrainDistance` |
| Two-subject framing | `frameGroupShot` | `frameGroupShot` |
| Orientation limit | `oriented`, `constrainOrientation` | inline orientation, `constrainYaw` |

## Evaluation order

Use this order for every tick:

1. Resolve position, look-at, and axis sample ticks.
2. Resolve anchors and fight basis.
3. Apply anchor offsets and interpolated keyframes.
4. Filter look-at position using its shot-local velocity.
5. Apply minimum/maximum subject distance to the desired camera position.
6. Apply two-subject framing to the desired camera position.
7. Filter camera position toward that final target using shot-local velocity and acceleration.
8. Derive yaw and pitch.
9. Limit yaw change.
10. Apply Java-only Bukkit collision correction.

The previous camera position, camera velocity, previous look-at, look-at velocity, previous yaw,
and held group-framing distance are shot-local state. Reset all of them at a cut. `max-speed`
limits velocity and `max-acceleration` limits the per-tick velocity-vector change. Framing must
produce a target for this filter; it must not overwrite the filtered position afterward.

## Shared constants

Keep these values identical in both evaluators:

- Preview vertical FOV: `55` degrees
- Subject body radius: `1.05`
- Group framing padding: `1.12`
- Group framing return multiplier: `0.985` per tick

## Golden contract

`input.json` describes deterministic parametric tracks and combat events. Java produces
`expected.json`; Java and TypeScript both validate every selected shot and tick against it.

Output sample components are:

1. `x`
2. `y`
3. `z`
4. `yaw`
5. `pitch`

Java stores yaw and pitch as floats while TypeScript uses doubles, so the cross-language absolute
tolerance is `1e-4`.

## Runtime coordinate boundary

`CameraPoint.x/y/z` and `CameraSample.x/y/z` are optical lens coordinates. Three.js places its
camera directly at those coordinates. AdvancedReplay instead moves a standing player NPC by its
feet, while Minecraft spectates from the NPC eye. `HighlightReplayComposer` must therefore write
the NPC at `CameraPoint.y - 1.62` for both spawn and every movement packet. Keep this adapter
outside the shared evaluator and verify it in `HighlightReplayComposerOrientationTest`.
