extends SceneTree

const Surface = preload("res://game3d/native_3d_viewport.tscn")
const Graph = preload("res://game3d/scene_graph.gd")
var proposals: Array = []
var move_proposals: Array = []

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var surface := Surface.instantiate()
	var target := SubViewport.new()
	target.size = Vector2i(800,600)
	root.add_child(target)
	target.add_child(surface)
	var graph := Graph.new()
	var id := graph.add_object_at("cube", Vector3.ZERO)
	surface.apply_document(graph.snapshot(), id, 10)
	if not surface.has_signal("scale_requested"):
		push_error("No viewport resize proposal signal")
		quit(1)
		return
	surface.scale_requested.connect(func(owner: int, revision: int, size: Vector3):
		proposals.append([owner, revision, size]))
	surface.set_scale_enabled(true)
	var camera: Camera3D = surface.get_node("WorkbenchCamera")
	await process_frame
	var start := camera.unproject_position(Vector3.UP * 1.1)
	var pivot := camera.unproject_position(Vector3.ZERO)
	var end := start + (start - pivot) * 0.75
	_press(surface, 0, start)
	_drag(surface, 0, end)
	var geometry: Node3D = surface._renderer.get_node(id)
	if geometry.scale.y <= 1.0 or geometry.scale.x != 1.0:
		return _fail("Resize should immediately affect only Y while dragging")
	_release(surface, 0, end)
	if proposals.size() != 1 or proposals[0][0] != id or proposals[0][1] != 10 or proposals[0][2].y <= 1.0:
		return _fail("Resize should commit one valid proposal to Android")
	if geometry.scale != Vector3.ONE:
		return _fail("Viewport should restore transient scale until Android commits")
	_press(surface, 2, start)
	_drag(surface, 2, end)
	_press(surface, 3, start + Vector2(40, 40))
	_release(surface, 2, end)
	_release(surface, 3, start + Vector2(40, 40))
	if proposals.size() != 1 or geometry.scale != Vector3.ONE:
		return _fail("A second pointer must cancel resize and restore scale")
	# Rotation around Z maps the local X square onto the world Y line.
	graph.set_transform(id, Vector3.ZERO, Vector3(0, 0, 90), Vector3.ONE)
	surface.apply_document(graph.snapshot(), id, 11)
	await process_frame
	_press(surface, 4, start)
	_drag(surface, 4, end)
	_release(surface, 4, end)
	if proposals.size() != 2 or proposals[1][1] != 11 or proposals[1][2].x <= 1.0 or proposals[1][2].y != 1.0:
		return _fail("A rotated model's handle must resize its local axis")
	_press(surface, 5, start)
	_drag(surface, 5, end)
	surface.apply_document(graph.snapshot(), id, 12)
	_release(surface, 5, end)
	if proposals.size() != 2 or surface._renderer.get_node(id).scale != Vector3.ONE:
		return _fail("New document revision must invalidate a pending resize")
	surface.set_scale_enabled(false)
	surface.set_move_enabled(true)
	surface.move_requested.connect(func(_owner: int, _revision: int, position: Vector3):
		move_proposals.append(position))
	_press(surface, 6, start)
	_drag(surface, 6, end)
	_release(surface, 6, end)
	if proposals.size() != 2 or move_proposals.size() != 1 or move_proposals[0].y <= 0.0:
		return _fail("Switching back to Move must translate, not resize")
	print("PASS: viewport touch resize, live preview, rotated local axes, cancellation and Move regression")
	quit()

func _press(surface: Node, index: int, point: Vector2) -> void:
	var e := InputEventScreenTouch.new()
	e.index = index
	e.position = point
	e.pressed = true
	surface._handle_touch(e)

func _drag(surface: Node, index: int, point: Vector2) -> void:
	var e := InputEventScreenDrag.new()
	e.index = index
	e.position = point
	surface._handle_drag(e)

func _release(surface: Node, index: int, point: Vector2) -> void:
	var e := InputEventScreenTouch.new()
	e.index = index
	e.position = point
	surface._handle_touch(e)

func _fail(detail: String) -> void:
	push_error(detail)
	quit(1)
