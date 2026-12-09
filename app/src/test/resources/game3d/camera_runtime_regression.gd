extends SceneTree
## Run with -- --export against the real Java-generated ZIP; without arguments,
## exercise ScenePlaytest directly and check the original bundled demo.

const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")
const POSITION := Vector3(6, 3, -4)
const ROTATION_DEGREES := Vector3(-23, 37, 8)
const FOLLOW_OFFSET := Vector3(0.0, 4.4, 7.3)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	if "--export" in OS.get_cmdline_user_args():
		await _export()
	else:
		await _direct()

func _direct() -> void:
	var graph := Graph.new()
	if graph.add_object("character") != 1:
		return _fail("Character fixture unavailable.")
	var floor_id := graph.add_object_at("plane", Vector3(0, -0.025, 0))
	if floor_id != 2 or not graph.set_transform(floor_id, Vector3(0, -0.025, 0), Vector3.ZERO, Vector3(16, 1, 16)):
		return _fail("The camera test needs an explicitly authored floor.")
	var legacy: Dictionary = graph.snapshot()
	var camera_id := graph.add_object_at("camera", POSITION)
	if camera_id != 3 or not graph.set_transform(camera_id, POSITION, ROTATION_DEGREES, Vector3.ONE):
		return _fail("The graph must authorize a placed camera with position and rotation.")
	# Explicit assignments keep this test independent of the Godot add_object defaults.
	if not graph.update_object(camera_id, {"active": false, "visible": true}):
		return _fail("The graph must represent a visible but inactive camera.")
	var inactive: Dictionary = graph.snapshot()
	if not graph.update_object(camera_id, {"active": true, "camera_preview": true}):
		return _fail("Activating a placed camera was refused.")
	var active: Dictionary = graph.snapshot()
	if not graph.update_object(camera_id, {"visible": false}):
		return _fail("Hiding an active camera was refused.")
	var hidden: Dictionary = graph.snapshot()
	var legacy_active := active.duplicate(true)
	legacy_active.objects[2].erase("camera_preview")
	var legacy_inactive := inactive.duplicate(true)
	legacy_inactive.objects[2].erase("camera_preview")
	for variant: Dictionary in [legacy, inactive, active, hidden, legacy_active, legacy_inactive]:
		var runtime := Play.new()
		if not runtime.configure(variant):
			return _fail("The camera variant was rejected: " + runtime.last_error)
		root.add_child(runtime)
		if not await _assert_runtime(runtime, variant == active or variant == legacy_active, "direct"):
			return
		runtime.free()
	var actorless := Graph.new()
	var only_camera := actorless.add_object_at("camera", POSITION)
	if only_camera <= 0 or not actorless.set_transform(only_camera, POSITION, ROTATION_DEGREES, Vector3.ONE) \
			or not actorless.update_object(only_camera, {"active": true, "camera_preview": true}):
		return _fail("Could not author a camera in a scene with no Character.")
	var camera_only := Play.new()
	if not camera_only.configure(actorless.snapshot()):
		return _fail("An active camera must load even with no Character.")
	root.add_child(camera_only)
	await physics_frame
	if is_instance_valid(camera_only.actor.player) or not _fixed_pose(camera_only):
		return _fail("A camera-only scene needs authored framing without spawning a Character.")
	camera_only.actor.restart()
	if not _fixed_pose(camera_only):
		return _fail("Restart lost the camera-only fixed pose.")
	camera_only.free()
	var demo_scene: PackedScene = load("res://game3d/demo_3d.tscn")
	var demo := demo_scene.instantiate()
	root.add_child(demo)
	await process_frame
	if not is_instance_valid(demo.player) or not _follow_pose(demo):
		return _fail("The original standalone demo must retain the standard camera and character.")
	demo.free()
	print("PASS: direct camera states, follow fallback, fixed framing, restart, no collider and original demo.")
	quit(0)

func _export() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if entry == null:
		return _fail("No project main scene in exported ZIP.")
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	for id: int in [1, 2, 3, 4, 3, 1]:
		# Scene switches recreate the runtime; no camera choice can leak between scenes.
		if not runner.switch_scene(id) or runner.runtime == null:
			return _fail("Switch to packaged scene %d failed: %s" % [id, runner.last_error])
		if id == 3:
			var anchor: Node3D = runner.runtime.renderer.get_node(4)
			if not is_instance_valid(anchor) or anchor.get_node_or_null("ImportedModel") == null:
				return _fail("Active-camera scene did not use the packaged GLB path.")
		if not await _assert_runtime(runner.runtime, id == 3, "export scene %d" % id):
			return
		if id == 3:
			if not runner.restart_current() or not _fixed_pose(runner.runtime):
				return _fail("SceneRunner restart lost the active camera.")
	print("PASS: real Java ZIP switches legacy, inactive, active+GLB, and hidden scenes without leaking camera state.")
	quit(0)

func _assert_runtime(runtime: Node3D, fixed: bool, label: String) -> bool:
	# The baseline camera eases toward the capsule while it settles onto the floor.
	for frame in range(45):
		await physics_frame
	var player: CharacterBody3D = runtime.actor.player
	if not is_instance_valid(player):
		return _bad(label + ": missing character.")
	if fixed and not _fixed_pose(runtime):
		return _bad(label + ": active viewport camera has wrong saved position or rotation.")
	if not fixed and not _follow_pose(runtime.actor):
		return _bad(label + ": no-camera fallback changed.")
	var camera_before: Vector3 = get_root().get_camera_3d().global_position
	player.velocity.x = 4.0
	for frame in range(12):
		await physics_frame
	player.velocity.x = 0.0
	if player.position.x < 0.25:
		return _bad(label + ": Character failed to move during test.")
	if fixed and not _fixed_pose(runtime):
		return _bad(label + ": fixed camera followed the moving character.")
	if not fixed and get_root().get_camera_3d().global_position.x < camera_before.x + 0.1:
		return _bad(label + ": fallback camera didn't track the moving character.")
	var ray := PhysicsRayQueryParameters3D.create(POSITION + Vector3.LEFT, POSITION + Vector3.RIGHT)
	if not runtime.get_world_3d().direct_space_state.intersect_ray(ray).is_empty():
		return _bad(label + ": camera marker or camera body collided with a ray.")
	runtime.actor.restart()
	if fixed and not _fixed_pose(runtime):
		return _bad(label + ": restart lost the exact fixed pose.")
	if not fixed and not _follow_pose(runtime.actor):
		return _bad(label + ": restart didn't restore the automatic framing.")
	return true

func _fixed_pose(runtime: Node3D) -> bool:
	var camera := runtime.get_viewport().get_camera_3d()
	var expected := Basis.from_euler(ROTATION_DEGREES * PI / 180.0)
	return is_instance_valid(camera) and camera.global_position.is_equal_approx(POSITION) \
		and camera.global_basis.is_equal_approx(expected)

func _follow_pose(actor: Node3D) -> bool:
	var camera := actor.get_viewport().get_camera_3d()
	return is_instance_valid(camera) and camera.global_position.distance_to(actor.player.global_position + FOLLOW_OFFSET) < 0.09

func _bad(message: String) -> bool:
	_fail(message)
	return false

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
