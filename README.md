# Plan3Room

Draw your apartment to scale and check whether furniture fits before you buy or move it.

- Add rooms by their measured inner size (cm), then drag corners or add corners for L-shapes and slanted walls; type exact wall lengths.
- Place furniture from presets (beds, sofas, wardrobes, kitchen and bath) or with your own width × depth × height.
- Objects that overlap or stick out of a room turn red; a selected object shows the free space to the nearest wall or furniture on each side.
- Snapping to a 5 cm grid, wall alignment and flush placement, undo/redo, pinch zoom. The plan is saved automatically on the device.

## Build

    ./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
    ./gradlew testDebugUnitTest

Pushing a tag `v*` makes CI build a signed release APK and attach it to a GitHub release, which the
[Powerkrieger F-Droid repository](https://powerkrieger.github.io/fdroid/repo) picks up.

## License

MIT, see [LICENSE](LICENSE).
