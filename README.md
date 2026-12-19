# Plan3Room

Draw your apartment to scale and check whether furniture fits before you buy or move it.

- Add rooms by their measured inner size (cm), then drag corners or add corners for L-shapes and slanted walls; type exact wall lengths.
- Walls have their own thickness (drawn outside the measured inner size) and rooms a ceiling height.
- Doors and windows sit on a wall at a measured distance from the corner. Doors show their swing (in or out, hinge left or right); windows have a sill height.
- Place furniture from presets (beds, sofas, wardrobes, kitchen and bath) or with your own width × depth × height.
- Objects that overlap, stick out of a room, block a door swing or are taller than the ceiling turn red; tall furniture in front of a window is marked yellow; a selected object shows the free space to the nearest wall or furniture on each side.
- Snap mode: rooms snap wall to wall with exactly one wall thickness between them (or into the corner between two rooms), furniture snaps flush against walls and turns parallel to nearby walls; guide lines show what something snapped to. With snap off everything moves freely.
- The total floor area of all rooms is always shown, along with how much of it furniture covers and how much stays free.
- Lock things in place: furniture one by one, rooms (with their walls, doors and windows) one by one or the whole floor plan at once. Locked things can't be moved, edited or deleted until unlocked; dragging them pans the view.
- Several named plans, saved automatically on the device; export, share and import plans as `.plan3room.json` files.
- Undo/redo, pinch zoom.

## Build

    ./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
    ./gradlew testDebugUnitTest

Pushing a tag `v*` makes CI build a signed release APK and attach it to a GitHub release, which the
[Powerkrieger F-Droid repository](https://powerkrieger.github.io/fdroid/repo) picks up.

## License

MIT, see [LICENSE](LICENSE).
