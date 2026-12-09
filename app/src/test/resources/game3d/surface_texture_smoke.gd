extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const NativeViewport = preload("res://game3d/native_3d_viewport.tscn")
const Play = preload("res://game3d/scene_playtest.gd")

func _initialize() -> void:
	_run.call_deferred()

func _run() -> void:
	var image := Image.create_empty(2, 2, false, Image.FORMAT_RGBA8)
	image.fill(Color("#dc3b27"))
	image.set_pixel(1, 1, Color("#26cc6b"))
	var bytes := image.save_png_to_buffer()
	var hash := HashingContext.new()
	hash.start(HashingContext.HASH_SHA256)
	hash.update(bytes)
	var binding := {"asset_id": hash.finish().hex_encode(), "format": "png"}
	var graph := Graph.new()
	var terrain := graph.add_object("terrain")
	var wall := graph.add_object("cube")
	var untouched := graph.add_object("cube")
	var sphere := graph.add_object("sphere")
	if not graph.update_object(terrain, {"surface_texture": binding}) or not graph.update_object(wall, {"surface_texture": binding}):
		_fail("Schema cannot author textures on terrain and wall.")
		return
	if graph.update_object(sphere, {"surface_texture": binding}) or graph.update_object(terrain, {"surface_texture": {"asset_id": binding.asset_id, "format": "gif"}}):
		_fail("Unsupported object or format bypassed scene graph validation.")
		return
	var doc := graph.snapshot()
	var copy := Graph.new()
	if not copy.load_snapshot(JSON.parse_string(JSON.stringify(doc))) or copy.get_object(terrain).surface_texture != binding:
		_fail("Texture references were lost when saving and reopening.")
		return
	if not copy.update_object(terrain, {"surface_texture": null}) or copy.get_object(terrain).has("surface_texture"):
		_fail("Removing a texture did not restore its previous material reference.")
		return
	var calls := {"count": 0}
	var resolver := func(id: String, format: String) -> PackedByteArray:
		calls.count += 1
		return bytes if id == binding.asset_id and format == "png" else PackedByteArray()
	var viewport := NativeViewport.instantiate()
	root.add_child(viewport)
	viewport.set_surface_texture_source(resolver)
	if not viewport.apply_document(doc, terrain, 1) or not _rendered(viewport._renderer, terrain, wall, untouched) or calls.count != 1:
		_fail("Editor did not render distinct textured materials or resolve a shared image once.")
		return
	viewport.apply_document(doc, wall, 2)
	if calls.count != 1:
		_fail("Editor decoded a shared image again when rebuilding unchanged materials.")
		return
	var bad := Play.new()
	if bad.configure(doc) or not bad.last_error.contains("Textura"):
		_fail("Runtime accepted an unresolved texture without an explicit error.")
		return
	bad.free()
	var play := Play.new()
	if not play.configure(doc, null, Callable(), resolver):
		_fail("Runtime could not validate the texture: " + play.last_error)
		return
	root.add_child(play)
	if not _rendered(play.renderer, terrain, wall, untouched):
		_fail("Runtime materials differ from editor.")
		return
	play.free()
	viewport.free()
	print("PASS: terrain and wall UV/material, caching, persistence, removal and runtime asset validation.")
	quit(0)

func _rendered(renderer: RefCounted, terrain: int, wall: int, untouched: int) -> bool:
	var terrain_mesh: MeshInstance3D = renderer.get_node(terrain).get_node("Shape")
	var wall_mesh: MeshInstance3D = renderer.get_node(wall).get_node("Shape")
	var untouched_mesh: MeshInstance3D = renderer.get_node(untouched).get_node("Shape")
	var a := terrain_mesh.get_active_material(0) as StandardMaterial3D
	var b := wall_mesh.get_active_material(0) as StandardMaterial3D
	var c := untouched_mesh.get_active_material(0) as StandardMaterial3D
	if a == null or b == null or c == null or a.albedo_texture == null or b.albedo_texture != a.albedo_texture or c.albedo_texture != null:
		return false
	if a.vertex_color_use_as_albedo or a.albedo_color != Color.WHITE or b.albedo_color != Color.WHITE:
		return false
	var uv: PackedVector2Array = terrain_mesh.mesh.surface_get_arrays(0)[Mesh.ARRAY_TEX_UV]
	return uv.has(Vector2.ZERO) and uv.has(Vector2.ONE) and a.albedo_texture.get_image().get_pixel(1, 1).is_equal_approx(Color("#26cc6b"))

func _fail(reason: String) -> void:
	printerr(reason)
	quit(1)
