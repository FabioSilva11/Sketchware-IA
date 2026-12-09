extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const HEIGHTS := [1.0, 1.0, 1.0, 1.0, -1.25, 1.0, 1.0, 1.0, 1.0]

func _initialize() -> void:
	_verify.call_deferred()

func _verify() -> void:
	var g := Graph.new()
	var terrain_id := g.add_object("terrain", "Vale")
	if terrain_id <= 0:
		return _fail("Terrain was missing from the graph.")
	var baseline := g.get_object(terrain_id)
	if baseline.scale != [16.0, 1.0, 16.0] or baseline.terrain.surface != "grass" or baseline.terrain.heights != [0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0]:
		return _fail("Terrain must start as an explicit flat grass tile at world size 16×16: %s" % baseline)
	if not g.update_object(terrain_id, {"terrain": {"surface":"grass","heights":HEIGHTS}}):
		return _fail("Could not save the authored terrain shape and surface.")
	if not g.set_transform(terrain_id, Vector3(3, 2, -2), Vector3(0, 24, 0), Vector3(16, 2, 8)):
		return _fail("Could not resize/rotate an authored terrain.")
	var authored := g.snapshot()
	var invalid_settings: Array = [null, {"heights":HEIGHTS}, {"surface":"sand","heights":HEIGHTS},
		{"surface":"grass","heights":[1,2,3]}, {"surface":"grass","heights":[1,2,3,4,5,6,7,8,INF]},
		{"surface":"grass","heights":[1,2,3,4,5,6,7,8,-4.1]}, {"surface":"grass","heights":[1,2,3,4,5,6,7,8,"0"]},
		{"surface":"grass","heights":HEIGHTS,"texture":"path.png"}]
	for settings: Variant in invalid_settings:
		var invalid := authored.duplicate(true)
		if settings == null:
			invalid.objects[0].erase("terrain")
		else:
			invalid.objects[0].terrain = settings
		if g.load_snapshot(invalid) or g.snapshot() != authored:
			return _fail("Malformed terrain settings were accepted or mutated loaded data.")
	var reloaded := Graph.new()
	if not reloaded.from_json(g.to_json()) or reloaded.snapshot() != authored or reloaded.to_legacy() != null:
		return _fail("Terrain did not round-trip or leaked into the legacy voxel format.")
	var world := Node3D.new()
	root.add_child(world)
	var renderer := Renderer.new()
	renderer.rebuild(world, authored.objects)
	var anchor: Node3D = renderer.get_node(terrain_id)
	var view := Camera3D.new()
	world.add_child(view)
	# A horizontal ray through the empty space under an elevated corner
	# enters its AABB but misses the terrain triangles.
	var miss: Vector3 = anchor.global_transform * Vector3(-0.48, -0.5, -0.54)
	var look: Vector3 = anchor.global_transform * Vector3(-0.48, -0.5, 0.54)
	view.position = miss
	view.look_at(look)
	if renderer.pick(view, view.unproject_position(look)) != 0:
		return _fail("Terrain precise picking treated empty space as solid AABB.")
	view.position = anchor.global_position + Vector3.UP * 12
	view.look_at(anchor.global_position, Vector3.FORWARD)
	if renderer.pick(view, view.unproject_position(anchor.global_position)) != terrain_id or not renderer.select(terrain_id):
		return _fail("Editor failed to select the rendered terrain.")
	world.free()
	var runtime := Play.new()
	if not runtime.configure(authored):
		return _fail("Terrain graph did not open in runtime.")
	root.add_child(runtime)
	for frame in range(4):
		await physics_frame
	anchor = runtime.renderer.get_node(terrain_id)
	var shape := anchor.get_node_or_null("Shape") as MeshInstance3D
	if shape == null or not shape.is_visible_in_tree() or runtime.solid_count != 1:
		return _fail("Terrain should create one visible mesh and one static collider.")
	var colors := (shape.mesh as ArrayMesh).surface_get_arrays(0)[Mesh.ARRAY_COLOR] as PackedColorArray
	if colors.size() < 9 or colors[0].g <= colors[0].r or colors[0].g <= colors[0].b or colors[0].is_equal_approx(colors[colors.size() / 2]):
		return _fail("Grass should be green with non-uniform color detail.")
	var below_centre := anchor.global_transform * Vector3(0, HEIGHTS[4], 0)
	if not _ray_matches(runtime, below_centre):
		return _fail("Collision bridged over the authored depression or inverted its normals.")
	var faces := shape.mesh.get_faces()
	for index in range(0, faces.size(), 33):
		var sample: Vector3 = anchor.global_transform * ((faces[index] + faces[index + 1] + faces[index + 2]) / 3.0)
		if not _ray_matches(runtime, sample):
			return _fail("Transformed render triangle and terrain collider disagree: %s" % sample)
	if not _ray(runtime, Vector3(200,0,200)).is_empty() or not _ray(runtime, below_centre, true).is_empty():
		return _fail("Unexpected auto floor or underside collision.")
	runtime.free()
	for field in ["visible", "active"]:
		var disabled := authored.duplicate(true)
		disabled.objects[0][field] = false
		runtime = Play.new()
		if not runtime.configure(disabled):
			return _fail("Terrain visible/active variant could not be configured.")
		root.add_child(runtime)
		await physics_frame
		if runtime.solid_count != 0 or not _ray(runtime, below_centre).is_empty():
			return _fail("Hidden or inactive terrain must not collide.")
		runtime.free()
	print("PASS: authored terrain schema, green detail, exact editor picking, transformed triangle collision, no floor.")
	quit(0)

func _ray_matches(runtime: Node3D, point: Vector3) -> bool:
	var hit := _ray(runtime, point)
	return not hit.is_empty() and (hit.position as Vector3).distance_to(point) < 0.001 and (hit.normal as Vector3).y > 0

func _ray(runtime: Node3D, point: Vector3, reverse := false) -> Dictionary:
	var direction := Vector3.UP * (-1 if reverse else 1)
	return runtime.get_world_3d().direct_space_state.intersect_ray(
		PhysicsRayQueryParameters3D.create(point + direction * 20, point - direction * 20))

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
