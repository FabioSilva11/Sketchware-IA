extends SceneTree
## Run against the unpacked, actual Java-exported physics-box.zip.
const START := Vector3(0, 4, 0)
const SIZE := Vector3(1, 2, 1.5)
const WITNESS_OFFSET := Vector3(12, 0, 0)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if entry == null:
		return _fail("No actual exported Godot main scene.")
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	if not runner.restart_current():
		return _fail("Could not initialize first scene before measuring physics.")
	for id: int in [1, 2, 3, 4, 1]:
		if not runner.switch_scene(id) or runner.runtime == null:
			return _fail("Couldn't play exported scene %d: %s" % [id, runner.last_error])
		var runtime: Node3D = runner.runtime
		if is_instance_valid(runtime.actor.player):
			return _fail("Adding a physics box must not create a Character.")
		var witness: Node3D = runtime.renderer.get_node(3)
		var glb: Node3D = runtime.renderer.get_node(4)
		var anchor: Node3D = runtime.renderer.get_node(2)
		if glb.get_node_or_null("ImportedModel") == null:
			return _fail("The real ZIP lost its pre-staged GLB.")
		if is_instance_valid(anchor) and not anchor.find_children("*", "MeshInstance3D", true, false).is_empty():
			return _fail("The editor marker leaked a duplicate box into the game.")
		var bodies := runtime.find_children("*", "RigidBody3D", true, false)
		if id >= 3:
			if not bodies.is_empty():
				return _fail("Hidden or inactive physics box created a live body in scene %d." % id)
			for frame in range(8):
				await physics_frame
			if not witness.position.is_equal_approx(START + WITNESS_OFFSET):
				return _fail("Typed getters did not use original authored fallback for inactive box.")
			continue
		if bodies.size() != 1:
			return _fail("Expected exactly one authored dynamic box.")
		var body := bodies.front() as RigidBody3D
		var col := body.find_children("*", "CollisionShape3D", false, false)
		var mesh := body.find_children("*", "MeshInstance3D", false, false)
		if not body.position.is_equal_approx(START) or not is_equal_approx(body.mass, 100.0 if id == 1 else 0.1) \
				or not is_equal_approx(body.gravity_scale, 1.0 if id == 1 else 0.0) or col.size() != 1 or mesh.size() != 1:
			return _fail("Dynamic body failed to carry authored pose/settings or distinct mesh/collider nodes.")
		var box := (col.front() as CollisionShape3D).shape as BoxShape3D
		var rendered_box := (mesh.front() as MeshInstance3D).mesh as BoxMesh
		if box == null or rendered_box == null or not box.size.is_equal_approx(SIZE) or not rendered_box.size.is_equal_approx(SIZE):
			return _fail("Nonuniform dimensions not shared by the distinct collision and render resources.")
		for frame in range(110 if id == 1 else 35):
			await physics_frame
		if id == 1:
			# Platform at y=1 with height 0.2; body half-height 1. Box center should
			# stop near 2.1, rather than falling farther to the default floor.
			if body.position.y < 1.95 or body.position.y > 2.25 or absf(body.linear_velocity.y) > 0.1:
				return _fail("Body did not fall onto and settle on the authored platform: %s" % body.position)
		elif not body.position.is_equal_approx(START):
			return _fail("Box fell despite disabled gravity.")
		if witness.position.distance_to(body.position + WITNESS_OFFSET) > 0.025:
			return _fail("Visual-block get_x/y/z did not read the live body.")
		body.linear_velocity = Vector3(3, 2, 1)
		body.angular_velocity = Vector3.ONE
		runtime.actor.restart()
		if not body.position.is_equal_approx(START) or not body.linear_velocity.is_zero_approx() \
				or not body.angular_velocity.is_zero_approx() \
				or not body.basis.is_equal_approx(Basis(Vector3.UP, PI / 6)):
			return _fail("Restart did not restore authored pose and clear both velocities.")
		var clean := runtime.renderer.get_node(2) as Node3D
		if not clean.position.is_equal_approx(START):
			return _fail("Simulator position leaked back to the authored marker.")
	print("PASS: native ZIP physics box falls/lands only with gravity, correct mass and live getter, disabled inert, restart clears velocities.")
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
