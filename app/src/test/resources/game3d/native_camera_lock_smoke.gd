extends SceneTree

const Surface = preload("res://game3d/native_3d_viewport.tscn")
const Graph = preload("res://game3d/scene_graph.gd")
var selected: Array[int] = []
var placements: Array[Vector3] = []
var proposals: Array = []
var scales: Array = []

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var surface := Surface.instantiate()
	var target := SubViewport.new()
	target.size = Vector2i(800, 600)
	root.add_child(target)
	target.add_child(surface)
	var graph := Graph.new()
	var id := graph.add_object_at("cube", Vector3.ZERO)
	surface.apply_document(graph.snapshot(), id, 10)
	await process_frame
	if not surface.has_method("set_navigation_locked"):
		return _fail("Viewport must expose editor-only navigation lock")
	surface.object_selected.connect(func(picked: int): selected.append(picked))
	surface.placement_requested.connect(func(x: float, y: float, z: float): placements.append(Vector3(x, y, z)))
	surface.move_requested.connect(func(owner: int, revision: int, position: Vector3):
		proposals.append([owner, revision, position]))
	surface.scale_requested.connect(func(owner: int, revision: int, scale: Vector3):
		scales.append([owner, revision, scale]))
	var camera: Camera3D = surface.get_node("WorkbenchCamera")
	var start := camera.global_transform
	var camera_size := camera.size
	var projection := camera.projection
	var point := camera.unproject_position(Vector3.ZERO)
	surface.set_navigation_locked(true)
	_touch(surface, 0, Vector2(40, 40), true)
	_drag(surface, 0, Vector2(130, 80))
	_touch(surface, 0, Vector2(40, 40), false)
	_touch(surface, 0, Vector2(40, 40), true)
	_touch(surface, 1, Vector2(80, 60), true)
	_drag(surface, 0, Vector2(160, 90))
	_drag(surface, 1, Vector2(350, 175))
	_touch(surface, 1, Vector2(350, 175), false)
	_touch(surface, 0, Vector2(160, 90), false)
	var wheel := InputEventMouseButton.new()
	wheel.position = point
	wheel.pressed = true
	wheel.button_index = MOUSE_BUTTON_WHEEL_UP
	surface._handle_mouse_button(wheel)
	if surface.choose_view("top") or surface.focus_selected():
		return _fail("An explicit reframe must not bypass a locked editing camera")
	if camera.global_transform != start or camera.projection != projection or camera.size != camera_size or not selected.is_empty():
		return _fail("Locked drags/pinch/wheel must not reframe or register a tap")
	_touch(surface, 0, point, true)
	_touch(surface, 0, point, false)
	if selected != [id]:
		return _fail("Locked viewport still needs ordinary selection")
	surface.set_placement_enabled(true)
	_touch(surface, 0, Vector2(40, 40), true)
	_drag(surface, 0, Vector2(130, 80))
	_touch(surface, 0, Vector2(40, 40), false)
	if not placements.is_empty():
		return _fail("Camera lock drag must not become a placement tap")
	_touch(surface, 0, point, true)
	_touch(surface, 0, point, false)
	if placements.size() != 1:
		return _fail("Locked viewport still needs ordinary placement")
	var mesh: Node3D = surface._renderer.get_node(id)
	var end := point + Vector2(64, 15)
	_touch(surface, 0, point, true)
	_drag(surface, 0, end)
	if mesh.position.is_equal_approx(Vector3.ZERO) or absf(mesh.position.y) > 0.001:
		return _fail("Locked body drag must move the selected cube live along its ground plane")
	_touch(surface, 0, end, false)
	if proposals.size() != 1 or proposals[0][0] != id or proposals[0][1] != 10 			or camera.global_transform != start or mesh.position != Vector3.ZERO:
		return _fail("Body drag must commit one proposal, restore transient transform and leave camera fixed")
	_touch(surface, 0, point, true)
	_drag(surface, 0, end)
	_touch(surface, 1, point + Vector2(30, 30), true)
	_touch(surface, 0, end, false)
	_touch(surface, 1, point + Vector2(30, 30), false)
	if proposals.size() != 1 or mesh.position != Vector3.ZERO:
		return _fail("A second touch must restore tentative position, without committing")
	_touch(surface, 0, point, true)
	_drag(surface, 0, end)
	surface.apply_document(graph.snapshot(), id, 11)
	_touch(surface, 0, end, false)
	if proposals.size() != 1 or surface._renderer.get_node(id).position != Vector3.ZERO:
		return _fail("Document revisions must cancel a body drag")
	_touch(surface, 0, point, true)
	_drag(surface, 0, end)
	surface.set_navigation_locked(false)
	_touch(surface, 0, end, false)
	if proposals.size() != 1 or camera.global_transform != start:
		return _fail("Unlocking should cancel a pending gesture, not change position or framing")
	_touch(surface, 0, Vector2(40, 40), true)
	_drag(surface, 0, Vector2(130, 80))
	_touch(surface, 0, Vector2(130, 80), false)
	if camera.global_transform == start:
		return _fail("Unlocking must restore camera gestures")
	if not surface.choose_view("front"):
		return _fail("Unlocking must restore explicit views")
	start = camera.global_transform
	point = camera.unproject_position(Vector3.ZERO)
	surface.set_navigation_locked(true)
	surface.set_move_enabled(false, 0.25)
	end = point + Vector2(60, -25)
	_touch(surface, 0, point, true)
	_drag(surface, 0, end)
	_touch(surface, 0, end, false)
	if (proposals.size() != 2 or not is_zero_approx(proposals[1][2].z) or proposals[1][2].y <= 0.0
			or not is_equal_approx(proposals[1][2].x / 0.25, roundf(proposals[1][2].x / 0.25))):
		return _fail("Front view body drag must snap on its visible XY plane")
	var handle := camera.unproject_position(Vector3.RIGHT * 1.1)
	end = handle + (handle - point) * 0.75
	surface.set_move_enabled(true, 0.25)
	_touch(surface, 0, handle, true)
	_drag(surface, 0, end)
	_touch(surface, 0, end, false)
	if proposals.size() != 3 or proposals[2][2].x <= 0.0 or not is_zero_approx(proposals[2][2].y):
		return _fail("Axis Move must still work when editing camera is locked")
	surface.set_move_enabled(false)
	surface.set_scale_enabled(true)
	_touch(surface, 0, handle, true)
	_drag(surface, 0, end)
	_touch(surface, 0, end, false)
	if scales.size() != 1 or scales[0][2].x <= 1.0 or camera.global_transform != start:
		return _fail("Axis Scale must still work when editing camera is locked and must not reframe")
	print("PASS: editor camera lock, tap placement and selection, direct object drag and cancellation")
	quit()

func _touch(surface: Node, index: int, point: Vector2, pressed: bool) -> void:
	var event := InputEventScreenTouch.new()
	event.index = index
	event.position = point
	event.pressed = pressed
	surface._handle_touch(event)

func _drag(surface: Node, index: int, point: Vector2) -> void:
	var event := InputEventScreenDrag.new()
	event.index = index
	event.position = point
	surface._handle_drag(event)

func _fail(detail: String) -> void:
	push_error(detail)
	quit(1)
