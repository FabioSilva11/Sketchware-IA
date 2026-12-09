extends SceneTree
## Run the unpacked native Java export. Entry scenes visit each compatible state.
const AUTHORED := Vector3(-4, 0, 2)
const MARKER := Vector3(4, 0, -4)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if entry == null:
		return _fail("Main scene missing from spawn point ZIP.")
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	if not runner.restart_current():
		return _fail("Could not reset the first packaged scene before measuring its exact spawn.")
	var expected_basis := Basis.from_euler(Vector3(-23, 37, 8) * PI / 180.0)
	var character_basis := Basis.IDENTITY
	for id: int in [1, 2, 3, 4, 5, 6, 7, 3]:
		if not runner.switch_scene(id) or runner.runtime == null:
			return _fail("Could not run scene %d: %s" % [id, runner.last_error])
		var runtime: Node3D = runner.runtime
		var player: CharacterBody3D = runtime.actor.player
		if id == 7:
			if is_instance_valid(player):
				return _fail("A marker placed by itself must not create a player.")
		else:
			var spawn := MARKER if id == 3 else AUTHORED
			if not is_instance_valid(player) or not player.position.is_equal_approx(spawn):
				return _fail("Unexpected startup position in scene %d: %s" % [id, player.position if player != null else "no player"])
			var mesh := player.get_node("Mesh") as Node3D
			if id == 1:
				character_basis = mesh.basis
			elif not mesh.basis.is_equal_approx(character_basis):
				return _fail("Marker link changed the authored Character orientation.")
			player.position += Vector3(2, 1, 1)
			runtime.actor.restart()
			if not player.position.is_equal_approx(spawn):
				return _fail("Restart didn't use the same spawn policy for scene %d." % id)
		await physics_frame
		await physics_frame
		var camera := root.get_camera_3d()
		var light_anchor: Node3D = runtime.renderer.get_node(3)
		var glb: Node3D = runtime.renderer.get_node(5)
		if not is_instance_valid(camera) or not camera.global_position.is_equal_approx(Vector3(6, 3, -4)) \
				or not camera.global_basis.is_equal_approx(expected_basis) \
				or light_anchor.get_node_or_null("PointLight") == null or glb.get_node_or_null("ImportedModel") == null:
			return _fail("Spawn linking changed camera, world light or staged GLB scene %d." % id)
		if id != 7 and not _active_trigger(runtime):
			return _fail("Spawn linking stopped the independent authored Trigger.")
		var marker: Node3D = runtime.renderer.get_node(6)
		if is_instance_valid(marker) and not marker.find_children("*", "MeshInstance3D", true, false).is_empty():
			return _fail("Editor spawn marker leaked into the game.")
		var query := PhysicsRayQueryParameters3D.create(MARKER + Vector3(-1, 0.4, 0), MARKER + Vector3(1, 0.4, 0))
		if is_instance_valid(player):
			query.exclude = [player.get_rid()]
		if not runtime.get_world_3d().direct_space_state.intersect_ray(query).is_empty():
			return _fail("Spawn marker created a physics collider in scene %d." % id)
	print("PASS: real ZIP keeps old/unlinked/inactive/hidden spawn; explicit active link on startup and restart; no auto actor/marker/collider; camera/light/trigger/GLB preserved.")
	quit(0)

func _active_trigger(runtime: Node3D) -> bool:
	for child: Node in runtime.find_children("*", "Area3D", true, false):
		var area := child as Area3D
		if area.monitoring and area.global_position.is_equal_approx(Vector3(40, 1, -7)):
			return true
	return false

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
