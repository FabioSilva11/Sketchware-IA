extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var graph := Graph.new()
	var first := graph.add_object_at("world_text", Vector3(0, 1.5, -3))
	if not _check(first > 0, "insert Texto 3D"):
		quit(1)
		return
	var second := graph.add_object("world_text")
	var caption := "Saída • Fase 1"
	var ok := _check(second > first and graph.get_object(first).world_text == "Texto", "defaults and distinct IDs")
	ok = _check(graph.update_object(first, {"world_text": caption}), "edit caption") and ok
	for invalid: String in ["", "  ", "linha\n2", "a".repeat(81)]:
		ok = _check(not graph.update_object(first, {"world_text": invalid}), "reject invalid caption") and ok
	var saved := graph.to_json()
	ok = _check(graph.undo() and graph.get_object(first).world_text == "Texto", "single undo") and ok
	var reopened := Graph.new()
	ok = _check(reopened.from_json(saved) and reopened.get_object(first).world_text == caption, "reopen preserves caption") and ok
	var world := Node3D.new()
	root.add_child(world)
	var camera := Camera3D.new()
	world.add_child(camera)
	camera.position = Vector3(0, 1.65, 3)
	camera.make_current()
	var renderer := Renderer.new()
	for editor: bool in [true, false]:
		renderer.set_editor_markers(editor)
		renderer.rebuild(world, reopened.objects())
		var anchor := renderer.get_node(first)
		var label := anchor.get_node_or_null("WorldText") as Label3D if anchor != null else null
		ok = _check(label != null and label.text == caption and label.global_position.is_equal_approx(Vector3(0, 1.5, -3)), "real Label3D in editor and runtime") and ok
		ok = _check(anchor != null and anchor.find_children("*", "CollisionObject3D").is_empty(), "no collision") and ok
		ok = _check(renderer.pick(camera, camera.unproject_position(Vector3(0, 1.65, -3))) == first,
			"tap within text glyphs selects world object") and ok
	ok = _check(reopened.update_object(first, {"active": false}), "allow explicit inactive state") and ok
	renderer.rebuild(world, reopened.objects())
	ok = _check(not renderer.get_node(first).visible, "inactive not rendered") and ok
	if ok:
		print("PASS: editable world-space Label3D, strict schema, undo, reopen, no collisions")
	quit(0 if ok else 1)

func _check(check: bool, message: String) -> bool:
	if not check:
		printerr("FAIL: ", message)
	return check
