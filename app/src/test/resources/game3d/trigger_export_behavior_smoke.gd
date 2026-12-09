extends SceneTree
## Run with the real runnable Java export. Cross the Area3D by moving the actual
## CharacterBody through Godot physics, never by emitting trigger signals directly.
const WITNESS_START := Vector3(0, 0, 10)
const WITNESS_ENTERED := Vector3(1, 0, 10)
const WITNESS_EXITED := Vector3(1, 0, 12)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if entry == null:
		return _fail("Missing ZIP main scene.")
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	for id: int in [1, 2, 3, 4, 5, 6, 1]:
		if not runner.switch_scene(id) or runner.runtime == null:
			return _fail("Cannot load scene %d: %s" % [id, runner.last_error])
		var runtime: Node3D = runner.runtime
		var anchor: Node3D = runtime.renderer.get_node(3)
		if is_instance_valid(anchor) and not anchor.find_children("*", "MeshInstance3D", true, false).is_empty():
			return _fail("Trigger wireframe leaked into ZIP runtime.")
		var witness: Node3D = runtime.renderer.get_node(2)
		var player: CharacterBody3D = runtime.actor.player
		if id >= 5:
			for frame in range(8):
				await physics_frame
			if is_instance_valid(player):
				return _fail("An actorless scene gained a demo actor.")
			if id == 5 and (not is_instance_valid(witness) or not witness.position.is_equal_approx(WITNESS_START)):
				return _fail("A static object or actorless scene triggered effects.")
			if id == 6 and (is_instance_valid(anchor) or is_instance_valid(witness)):
				return _fail("Blank ZIP scene inherited objects from previous scene.")
			continue
		if not is_instance_valid(player) or not is_instance_valid(witness):
			return _fail("Missing authored actor or witness in playable scene %d." % id)
		for frame in range(36):
			await physics_frame
		if not witness.position.is_equal_approx(WITNESS_START):
			return _fail("A trigger effect ran for the static body before the character entered scene %d." % id)
		if id == 1 or id == 4:
			if not _has_box_area(runtime):
				return _fail("Active trigger must be a real rotated, nonuniform Area3D box.")
		var ray := PhysicsRayQueryParameters3D.create(Vector3(-3, 1.5, 0), Vector3(3, 1.5, 0))
		if not runtime.get_world_3d().direct_space_state.intersect_ray(ray).is_empty():
			return _fail("Trigger incorrectly became a solid body in scene %d." % id)
		player.velocity.x = 5
		for frame in range(56):
			await physics_frame
		player.velocity.x = 0
		for frame in range(8):
			await physics_frame
		if absf(player.position.x) > 1.5:
			return _fail("Character could not cross into the trigger in scene %d: %s" % [id, player.position])
		if not witness.position.is_equal_approx(WITNESS_ENTERED if id == 1 else WITNESS_START):
			return _fail("Entry must run exactly once and only with an enabled trigger/program in scene %d: %s" % [id, witness.position])
		player.velocity.x = 5
		for frame in range(62):
			await physics_frame
		player.velocity.x = 0
		for frame in range(8):
			await physics_frame
		if player.position.x < 3:
			return _fail("Trigger blocked or stopped the Character during exit.")
		if not witness.position.is_equal_approx(WITNESS_EXITED if id == 1 else WITNESS_START):
			return _fail("Exit must run once and only with an enabled trigger/program in scene %d: %s" % [id, witness.position])
		runtime.actor.restart()
		for frame in range(10):
			await physics_frame
		if not witness.position.is_equal_approx(WITNESS_START):
			return _fail("Restart failed to restore the scene or leaked an exit event.")
	print("PASS: real exported trigger enters/exits exactly once by physics, no blocker/marker, no effects when disabled, hidden, unwired, or actorless.")
	quit(0)

func _has_box_area(runtime: Node3D) -> bool:
	for node: Node in runtime.find_children("*", "Area3D", true, false):
		var area := node as Area3D
		if not area.monitoring or not area.global_position.is_equal_approx(Vector3(0, 1, 0)):
			continue
		for child: Node in area.find_children("*", "CollisionShape3D", false, false):
			var box := (child as CollisionShape3D).shape as BoxShape3D
			if is_instance_valid(box) and box.size.is_equal_approx(Vector3(1, 2, 4)) \
					and area.global_basis.is_equal_approx(Basis(Vector3.UP, PI / 2)):
				return true
	return false

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
