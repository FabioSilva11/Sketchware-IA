extends SceneTree
## Runs against the real preview runtime (also used by the exported game).
const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")
const Demo = preload("res://game3d/demo_3d.tscn")

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var graph := Graph.new()
	var blank := _make_preview(graph)
	if blank == null:
		return
	await physics_frame
	if blank.actor.has_node("Terrain") or not _ray_floor(blank, 0.0).is_empty():
		return _fail("A project with no objects must not inherit the demo floor.")
	blank.free()

	if graph.add_object_at("character", Vector3(0, 1, 0)) <= 0:
		return _fail("Could not author character.")
	var no_floor := _make_preview(graph)
	if no_floor == null:
		return
	for i in range(110):
		await physics_frame
	if no_floor.actor.player.is_on_floor() or no_floor.actor.player.global_position.y >= -6.0:
		return _fail("Character without a floor should fall beyond the demo reset height.")
	no_floor.actor.restart()
	if no_floor.actor.player.global_position.y < 0.0:
		return _fail("The deliberate Restart action must still work.")
	no_floor.free()

	var plane := graph.add_object_at("plane", Vector3(0, -1, 0))
	if plane <= 0 or not graph.set_transform(plane, Vector3(0, -1, 0), Vector3.ZERO, Vector3(4, 1, 4)):
		return _fail("Could not author a floor from the palette's Plano.")
	var authored := _make_preview(graph)
	if authored == null:
		return
	for i in range(105):
		await physics_frame
	var contact := _ray_floor(authored, 1.75)
	if contact.is_empty() or not is_equal_approx(contact.position.y, -0.975):
		return _fail("Only the explicitly placed plane should provide the floor collision.")
	if not authored.actor.player.is_on_floor() or authored.actor.player.global_position.y >= 0.0:
		return _fail("The character did not land on the author's lower floor.")
	if not _ray_floor(authored, 4.0).is_empty():
		return _fail("The old floor remained outside the author's plane.")
	authored.free()

	var demo := Demo.instantiate()
	root.add_child(demo)
	await physics_frame
	await physics_frame
	if not demo.has_node("Terrain") or _ray_floor(demo, 0.0).is_empty():
		return _fail("The standalone demo lost its own floor.")
	demo.free()
	print("PASS: blank preview, authored plane and collision, no forced fall reset, manual restart, and unchanged demo floor.")
	quit(0)

func _make_preview(graph: RefCounted) -> Node3D:
	var runtime := Play.new()
	if not runtime.configure(graph.snapshot()):
		runtime.free()
		_fail("Preview could not open.")
		return null
	root.add_child(runtime)
	return runtime

func _ray_floor(runtime: Node3D, x: float) -> Dictionary:
	return runtime.get_world_3d().direct_space_state.intersect_ray(
		PhysicsRayQueryParameters3D.create(Vector3(x, 3, 0), Vector3(x, -3, 0)))

func _fail(message: String) -> void:
	push_error(message)
	quit(1)
