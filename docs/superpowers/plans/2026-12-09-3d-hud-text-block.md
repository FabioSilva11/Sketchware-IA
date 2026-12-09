# Texto HUD event block implementation plan

**Goal:** A native statement explicitly changes one authored 3D screen label on a user-chosen event, without changing saved widget text.

**Architecture:** The native catalog/codec admits one bounded literal and an explicit Texto HUD ID. The existing Godot VM stages text updates by ID in its event transaction; the runtime applies only committed writes to its CanvasLayer, resetting to authored values on restart.

**Tech Stack:** Android Java BlockView, Gson AST, Godot 4.7.2 GDScript.

- [ ] Write Java tests for catalog, round-trip, literal boundaries and bad target; GDScript tests for no auto-change, touch event change, reset and multi-statement rollback.
- [ ] Route the HUD palette category to the native typed picker and plain single-line input. Reject stale foreign IDs and incompatible 3D/palette shapes; never execute the literal as code.
- [ ] Stage mutations in the VM; update the runtime overlay only after a successful transaction. Hidden labels do not become visible. Scene storage/export retains authored data and the same runtime. No changes to the 2D editor or release flow.
- [ ] Run focused Java/Godot, actual exported ZIP and x86 Android UI (add widget and button, explicitly connect event/both labels, preview, restart). Report verification separately from publication. Keep the work private.
