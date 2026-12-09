extends RefCounted
## Renders validated SceneGraph records in the editor only. All transforms are
## local, rotations use degrees, and IDs remain independent of node paths.

const AXES := [Vector3.RIGHT, Vector3.UP, Vector3.BACK]
const HANDLE_LENGTH := 1.1
const ModelLoader = preload("glb_static_model_loader.gd")
const CharacterLoader = preload("glb_character_loader.gd")
const Graph = preload("scene_graph.gd")
const TerrainMesh = preload("terrain_mesh.gd")
const ImageAssets = preload("scene_hud_overlay.gd")
const MAX_SURFACE_IMAGES := 64
const SURFACE_PIXEL_BUDGET := 8 * 1024 * 1024
const MAX_VISIBLE_MODELS := 24
const MAX_DISTINCT_MODELS := 8
const MAX_MODEL_SOURCE_BYTES := 24 * 1024 * 1024

const COLORS := {
	"character": Color("#ff9e72"), "capsule": Color("#9c92ff"), "plane": Color("#5492b8"), "cone": Color("#e0b059"),
	"pyramid": Color("#d991b6"), "torus": Color("#dc7d6d"),
	"cube": Color("#638afa"), "sphere": Color("#d674ff"),
	"cylinder": Color("#50c7bd"), "platform": Color("#ffb368"),
	"ramp": Color("#f5ae70"), "triangular_prism": Color("#86b3ef"), "hemisphere": Color("#dc8fd2"),
}
const HALF_EXTENTS := {
	"character": Vector3(0.31, 0.45, 0.31), "capsule": Vector3(0.36, 0.70, 0.36), "plane": Vector3(0.75, 0.025, 0.75),
	"cone": Vector3(0.5, 0.5, 0.5), "pyramid": Vector3(0.5, 0.5, 0.5),
	"torus": Vector3(0.5, 0.15, 0.5),
	"cube": Vector3(0.5, 0.5, 0.5), "sphere": Vector3(0.5, 0.5, 0.5),
	"cylinder": Vector3(0.5, 0.5, 0.5), "platform": Vector3(0.75, 0.1, 0.75),
	"ramp": Vector3(0.75, 0.5, 0.75), "triangular_prism": Vector3(0.5, 0.5, 0.5),
	"hemisphere": Vector3(0.5, 0.5, 0.5),
}
const HIT_TOLERANCE := 0.000001

var selected_id: int:
	get:
		return _selected_id

var _selected_id := 0
var _resize_handles := false
var _editor_markers := true
var _fixed_scale_ids: Dictionary = {}
var _container: Node3D
var _selection_mesh: MeshInstance3D
var _nodes: Dictionary = {}
var _pickable: Dictionary = {}
var _meshes: Dictionary = {}
var _surface_meshes: Dictionary = {}
var _surface_materials: Dictionary = {}
var _surface_textures: Dictionary = {}
var _surface_tex_cache: Dictionary = {}
var _surface_tex_errors: Dictionary = {}
var _surface_rejected: Dictionary = {}
var _surface_left := SURFACE_PIXEL_BUDGET
var _surface_source: Callable
var _pick_regions: Dictionary = {}
var _pick_triangles: Dictionary = {}
var _local_bounds: Dictionary = {}
var _model_errors: Dictionary = {}
var _asset_resolver: Callable
var _character_model_source: Callable
var _character_loader := CharacterLoader.new()
var _model_loader := ModelLoader.new()
var _model_prototypes: Dictionary = {}
var _asset_rejections: Dictionary = {}
var _model_source_bytes := 0
var _model_count := 0

## Inject a project-scoped Callable(asset_id: String) -> PackedByteArray.
## A resolver must not be handed external paths; the validated digest is its only input.
## Setting a resolver clears the packed-model cache. Call rebuild to apply it.
func set_asset_resolver(resolver: Callable) -> void:
	_asset_resolver = resolver
	_model_loader.clear_cache()

## Editor reads a project-scoped digest and a fixed image format.
func set_surface_texture_source(source: Callable) -> void:
	_surface_source = source
	_surface_tex_cache.clear()

## Preview/export already validate and own decoded resources before rendering.
func set_surface_textures(textures: Dictionary) -> void:
	_surface_textures = textures

func surface_texture_load_errors() -> Dictionary:
	return _surface_tex_errors.duplicate()

## Separate project vault; not interchangeable with the static GLB resolver.
func set_character_model_source(source: Callable) -> void:
	_character_model_source = source

## Must be configured before rebuilding the world. Runtime keeps transform anchors only.
func set_editor_markers(enabled: bool) -> void:
	_editor_markers = enabled

func model_load_error(id: int) -> String:
	return _model_errors.get(id, "")

func model_load_errors() -> Dictionary:
	return _model_errors.duplicate()

## Object-local imported/primitive bounds, null if there is no geometry.
func local_bounds(id: int) -> Variant:
	return _local_bounds.get(id)

## Replacing the renderer's own container leaves other editor (camera, floor,
## lighting, etc.) nodes untouched. The input order need not be topological.
func rebuild(parent: Node3D, records: Array) -> void:
	_fixed_scale_ids.clear()
	var selection_to_keep := _selected_id
	if is_instance_valid(_container):
		_container.free()
	_nodes.clear()
	_pick_regions.clear()
	_pick_triangles.clear()
	_local_bounds.clear()
	_pickable.clear()
	_model_errors.clear()
	_model_prototypes.clear()
	_asset_rejections.clear()
	_prepare_surface_textures(records)
	_model_source_bytes = 0
	_model_count = 0
	_selected_id = 0
	_selection_mesh = null
	_container = Node3D.new()
	_container.name = "SceneGraphRender"
	parent.add_child(_container)

	var children: Dictionary = {}
	for record: Dictionary in records:
		var parent_id: int = record.parent_id
		if not children.has(parent_id):
			children[parent_id] = []
		children[parent_id].append(record)
	_add_children(_container, 0, children, true, false)
	_model_prototypes.clear()
	_asset_rejections.clear()
	select(selection_to_keep)

func get_node(id: int) -> Node3D:
	var node: Node3D = _nodes.get(id)
	return node if is_instance_valid(node) else null

func node_world_position(id: int) -> Vector3:
	var node := get_node(id)
	return node.global_position if node != null and node.is_inside_tree() else Vector3.ZERO

## False clears the current selection (including id == 0).
func select(id: int) -> bool:
	if is_instance_valid(_selection_mesh):
		_selection_mesh.free()
	_selection_mesh = null
	_selected_id = 0
	var node := get_node(id)
	if node == null or not _pickable.get(id, false):
		return false
	_selected_id = id
	_selection_mesh = MeshInstance3D.new()
	_selection_mesh.name = "SelectionAxes"
	var show_resize := _resize_handles and not _fixed_scale_ids.has(id)
	_selection_mesh.mesh = _create_axes(scale_directions(id) if show_resize else AXES, show_resize)
	_selection_mesh.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(_selection_mesh)
	_selection_mesh.top_level = true
	_selection_mesh.global_transform = Transform3D(Basis.IDENTITY, node.global_position)
	return true

func use_scale_handles(enabled: bool) -> void:
	if _resize_handles == enabled:
		return
	_resize_handles = enabled
	if _selected_id != 0:
		select(_selected_id)

func scale_directions(id: int) -> Array:
	var node := get_node(id)
	if node == null:
		return AXES
	var basis := node.global_basis
	return [basis.x.normalized(), basis.y.normalized(), basis.z.normalized()]

func set_live_scale(id: int, local: Vector3) -> bool:
	var node := get_node(id)
	if node == null or not local.is_finite() or not _pickable.get(id, false) or _fixed_scale_ids.has(id):
		return false
	node.scale = local
	return true

## Immediate feedback during one drag; the document is only changed on commit.
func set_live_position(id: int, local: Vector3) -> bool:
	var node := get_node(id)
	if node == null or not local.is_finite() or not _pickable.get(id, false):
		return false
	node.position = local
	if id == _selected_id and is_instance_valid(_selection_mesh):
		_selection_mesh.global_position = node.global_position
	return true

## Screen position is in the Camera3D viewport's coordinates. Transform the
## ray into object-local space, retaining WORLD-distance ray parameter t even
## for nonuniformly scaled/rotated descendants. No physics frame is needed.
func pick(camera: Camera3D, screen: Vector2) -> int:
	if not is_instance_valid(camera) or not camera.is_inside_tree():
		return 0
	if not camera.get_viewport().get_visible_rect().has_point(screen):
		return 0
	var direction := camera.project_ray_normal(screen)
	var origin := camera.project_position(screen, camera.near)
	var limit := origin.distance_to(camera.project_position(screen, camera.far))
	var best_id := 0
	var best_distance := INF
	for id: int in _pick_regions:
		if not _pickable[id]:
			continue
		var node := get_node(id)
		if node == null or not node.is_visible_in_tree():
			continue
		var world_transform := node.global_transform
		if not world_transform.is_finite() or not is_finite(world_transform.basis.determinant()) or world_transform.basis.determinant() == 0.0:
			continue
		var inverse := world_transform.affine_inverse()
		if not inverse.is_finite():
			continue
		var local_origin := inverse * origin
		var local_direction := inverse.basis * direction
		for bounds: AABB in _pick_regions[id]:
			var distance := _intersect_bounds(local_origin, local_direction, bounds)
			if distance >= 0.0 and distance <= limit and _pick_triangles.has(id):
				distance = _intersect_triangles(local_origin, local_direction, limit, _pick_triangles[id])
			if distance < 0.0 or distance > limit:
				continue
			if distance < best_distance - HIT_TOLERANCE or (
				absf(distance - best_distance) <= HIT_TOLERANCE and id < best_id
			):
				best_id = id
				best_distance = distance
	return best_id

func _add_children(parent: Node3D, parent_id: int, children: Dictionary, parent_shown: bool, parent_locked: bool) -> void:
	for record: Dictionary in children.get(parent_id, []):
		var id: int = record.id
		var shape: String = record.shape
		var hud := shape in ["hud_button", "hud_joystick"]
		if id <= 0 or _nodes.has(id) or (not hud and shape not in ["group", "model", "camera", "point_light", "collider_box", "trigger_box", "spawn_point", "physics_box", "world_text", "particles_3d", "terrain"] and not HALF_EXTENTS.has(shape)):
			continue
		var node := Node3D.new()
		node.name = "Object_%d" % id
		node.position = _axes(record.position)
		node.rotation_degrees = _axes(record.rotation)
		node.scale = _axes(record.scale)
		node.visible = record.active and record.visible
		parent.add_child(node)
		_nodes[id] = node
		if hud:
			_pickable[id] = false
			continue
		var shown: bool = parent_shown and node.visible
		var locked: bool = parent_locked or record.locked
		_pickable[id] = shown and not locked
		if shape == "camera":
			_fixed_scale_ids[id] = true
			node.visible = _editor_markers and record.visible
			_pickable[id] = parent_shown and node.visible and not locked
			if node.visible:
				_add_camera_marker(id, node)
		elif shape == "point_light":
			_fixed_scale_ids[id] = true
			var show_marker: bool = _editor_markers and record.visible
			node.visible = show_marker or shown
			_pickable[id] = parent_shown and show_marker and not locked
			if show_marker:
				_add_point_light_marker(id, node, record.active)
			if shown:
				_add_point_light(node, record.point_light)
		elif shape in ["collider_box", "trigger_box"]:
			node.visible = _editor_markers and record.visible
			_pickable[id] = parent_shown and node.visible and not locked
			if node.visible:
				_add_box_volume_marker(id, node, shape, record.active)
		elif shape == "spawn_point":
			_fixed_scale_ids[id] = true
			node.visible = _editor_markers and record.visible
			_pickable[id] = parent_shown and node.visible and not locked
			if node.visible:
				_add_spawn_point_marker(id, node, record.active)
		elif shape == "physics_box":
			node.visible = _editor_markers and record.visible
			_pickable[id] = parent_shown and node.visible and not locked
			if node.visible:
				_add_physics_box_editor_shape(id, node, record.active)
		elif shape == "particles_3d":
			node.visible = record.visible and (_editor_markers or record.active)
			_pickable[id] = parent_shown and node.visible and not locked
			if _editor_markers and node.visible:
				_add_particle_marker(id, node, record.active)
			elif shown:
				_add_particles(node, record.emitter)
		elif shape == "world_text":
			var label := Label3D.new()
			label.name = "WorldText"
			label.text = record.world_text
			label.font_size = 64
			label.pixel_size = 0.007
			label.outline_size = 8
			label.vertical_alignment = VERTICAL_ALIGNMENT_BOTTOM
			node.add_child(label)
			# Label3D's server bounds are not ready during rebuild. Compute the
			# single-line size synchronously and give it depth only for picking.
			var font: Font = label.font if label.font != null else ThemeDB.fallback_font
			var width := font.get_string_size(label.text, HORIZONTAL_ALIGNMENT_LEFT, -1, label.font_size).x * label.pixel_size
			var height := font.get_height(label.font_size) * label.pixel_size
			var bounds := AABB(Vector3(-width * 0.5, 0.0, 0.0), Vector3(width, height, 0.0)).grow(0.065)
			_local_bounds[id] = bounds
			_pick_regions[id] = [bounds]
		elif shape == "terrain":
			if shown:
				_add_terrain(id, node, record)
		elif shape == "model":
			var loaded := shown and _add_model(id, record.get("asset_id"), node)
			_pickable[id] = loaded and not locked
		elif shape != "group":
			var instance := MeshInstance3D.new()
			instance.name = "Shape"
			instance.mesh = _shape_mesh(shape)
			if shown:
				_apply_surface_texture(instance, record)
			node.add_child(instance)
			var half: Vector3 = HALF_EXTENTS[shape]
			_local_bounds[id] = instance.mesh.get_aabb() if shape in ["ramp", "triangular_prism", "hemisphere"] else AABB(-half, half * 2.0)
			_pick_regions[id] = [_local_bounds[id]]
			if _editor_markers and shown and shape == "character" and record.has("character_visual"):
				if _add_character_visual(node, id, record.character_visual):
					instance.hide()
		_add_children(node, id, children, parent_shown and node.visible, locked)

func _add_terrain(id: int, anchor: Node3D, record: Dictionary) -> void:
	var instance := MeshInstance3D.new()
	instance.name = "Shape"
	instance.mesh = TerrainMesh.build(record.terrain)
	_apply_surface_texture(instance, record)
	anchor.add_child(instance)
	_local_bounds[id] = instance.mesh.get_aabb()
	_pick_regions[id] = [_local_bounds[id].grow(0.0001)]
	if _editor_markers:
		_pick_triangles[id] = instance.mesh.get_faces()

func _prepare_surface_textures(records: Array) -> void:
	_surface_tex_errors.clear()
	_surface_materials.clear()
	_surface_rejected.clear()
	_surface_left = SURFACE_PIXEL_BUDGET
	var references := {}
	for item: Dictionary in records:
		if item.has("surface_texture"):
			var binding: Dictionary = item.surface_texture
			references[binding.asset_id + "." + binding.format] = true
	for key: String in _surface_tex_cache.keys():
		if not references.has(key):
			_surface_tex_cache.erase(key)
		else:
			_surface_left -= int(_surface_tex_cache[key].pixels)

func _surface_image(binding: Dictionary) -> Texture2D:
	var id: String = binding.asset_id
	if _surface_textures.has(id):
		return _surface_textures[id]
	var format: String = binding.format
	var key := id + "." + format
	if _surface_tex_cache.has(key):
		return _surface_tex_cache[key].texture
	if _surface_rejected.has(key):
		return null
	var data: Variant
	if _surface_source.is_valid() and _surface_left > 0 and _surface_tex_cache.size() + _surface_rejected.size() < MAX_SURFACE_IMAGES:
		data = _surface_source.call(id, format)
	var decoded: Image
	if data is PackedByteArray:
		decoded = ImageAssets.decode_image(data, id, format, _surface_left)
	if decoded == null:
		_surface_rejected[key] = true
		return null
	var pixels := decoded.get_width() * decoded.get_height()
	var texture := ImageTexture.create_from_image(decoded)
	_surface_left -= pixels
	_surface_tex_cache[key] = {"texture": texture, "pixels": pixels}
	return texture

func _apply_surface_texture(instance: MeshInstance3D, record: Dictionary) -> void:
	if not record.has("surface_texture"):
		return
	var binding: Dictionary = record.surface_texture
	var key: String = binding.asset_id + "." + binding.format
	if not _surface_materials.has(key):
		var texture := _surface_image(binding)
		if texture == null:
			_surface_tex_errors[record.id] = "Objeto #%d: textura inválida, ausente ou acima do limite." % record.id
			return
		var material := StandardMaterial3D.new()
		material.albedo_texture = texture
		material.roughness = 0.90
		_surface_materials[key] = material
	if record.shape != "terrain":
		instance.mesh = _surface_primitive(record.shape, instance.mesh)
	instance.material_override = _surface_materials[key]

## Primitive meshes ship with a UV atlas. Project each face across the whole
## image instead of sampling only one atlas tile; geometry and scale stay intact.
func _surface_primitive(shape: String, original: Mesh) -> ArrayMesh:
	if _surface_meshes.has(shape):
		return _surface_meshes[shape]
	var arrays := original.surface_get_arrays(0)
	var vert: PackedVector3Array = arrays[Mesh.ARRAY_VERTEX]
	var normal: PackedVector3Array = arrays[Mesh.ARRAY_NORMAL]
	var box := original.get_aabb()
	var uvs := PackedVector2Array()
	uvs.resize(vert.size())
	for index in vert.size():
		var point := (vert[index] - box.position) / box.size
		var axis := normal[index].abs()
		if axis.y >= axis.x and axis.y >= axis.z:
			uvs[index] = Vector2(point.x, point.z)
		elif axis.x >= axis.z:
			uvs[index] = Vector2(point.z if normal[index].x > 0 else 1.0 - point.z, 1.0 - point.y)
		else:
			uvs[index] = Vector2(point.x if normal[index].z > 0 else 1.0 - point.x, 1.0 - point.y)
	arrays[Mesh.ARRAY_TEX_UV] = uvs
	# Stock atlas tangents no longer correspond to these UVs. The albedo-only
	# material does not need tangent data.
	arrays[Mesh.ARRAY_TANGENT] = null
	var mesh := ArrayMesh.new()
	mesh.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays)
	_surface_meshes[shape] = mesh
	return mesh

func _add_character_visual(anchor: Node3D, id: int, binding: Dictionary) -> bool:
	if not _character_model_source.is_valid():
		return _model_failed(id, "O projeto não forneceu acesso ao boneco GLB.")
	var data: Variant = _character_model_source.call(binding.asset_id)
	if not data is PackedByteArray or data.is_empty():
		return _model_failed(id, "Boneco GLB não encontrado no projeto.")
	var visual := _character_loader.instantiate(data, binding.asset_id)
	if visual == null:
		return _model_failed(id, _character_loader.last_error)
	visual.name = "CharacterVisual"
	anchor.add_child(visual)
	return true

## A wire frustum facing Godot's camera-forward (-Z), never a Camera3D.
func _add_camera_marker(id: int, node: Node3D) -> void:
	var material := StandardMaterial3D.new()
	material.albedo_color = Color("#ae81ff")
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	var mesh := ImmediateMesh.new()
	mesh.surface_begin(Mesh.PRIMITIVE_LINES, material)
	var corners := [
		Vector3(-0.43, -0.28, -0.82), Vector3(0.43, -0.28, -0.82),
		Vector3(0.43, 0.28, -0.82), Vector3(-0.43, 0.28, -0.82),
	]
	for i in range(corners.size()):
		mesh.surface_add_vertex(Vector3.ZERO)
		mesh.surface_add_vertex(corners[i])
		mesh.surface_add_vertex(corners[i])
		mesh.surface_add_vertex(corners[(i + 1) % corners.size()])
	# Upright notch makes camera roll readable in the editor.
	mesh.surface_add_vertex(Vector3(-0.14, 0.28, -0.82))
	mesh.surface_add_vertex(Vector3(0.0, 0.47, -0.82))
	mesh.surface_add_vertex(Vector3(0.0, 0.47, -0.82))
	mesh.surface_add_vertex(Vector3(0.14, 0.28, -0.82))
	mesh.surface_end()
	var marker := MeshInstance3D.new()
	marker.name = "CameraMarker"
	marker.mesh = mesh
	marker.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(marker)
	_local_bounds[id] = AABB(Vector3(-0.47, -0.32, -0.87), Vector3(0.94, 0.84, 0.99))
	_pick_regions[id] = [
		AABB(Vector3(-0.20, -0.20, -0.28), Vector3(0.40, 0.40, 0.40)),
		AABB(Vector3(-0.47, -0.32, -0.87), Vector3(0.94, 0.84, 0.16)),
	]

func _add_particle_marker(id: int, node: Node3D, active: bool) -> void:
	var material := StandardMaterial3D.new()
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	material.albedo_color = Color("#fe9dd0") if active else Color("#adb2c4")
	var rays := ImmediateMesh.new()
	rays.surface_begin(Mesh.PRIMITIVE_LINES, material)
	for direction: Vector3 in [Vector3.UP, Vector3.DOWN, Vector3.LEFT, Vector3.RIGHT, Vector3.FORWARD, Vector3.BACK,
		Vector3(-1, 1, 0).normalized(), Vector3(1, 1, 0).normalized(), Vector3(-1, -1, 0).normalized(), Vector3(1, -1, 0).normalized()]:
		rays.surface_add_vertex(direction * 0.08)
		rays.surface_add_vertex(direction * 0.38)
	rays.surface_end()
	var marker := MeshInstance3D.new()
	marker.name = "ParticleMarker"
	marker.mesh = rays
	marker.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(marker)
	_local_bounds[id] = AABB(Vector3.ONE * -0.4, Vector3.ONE * 0.8)
	_pick_regions[id] = [_local_bounds[id]]

func _add_particles(node: Node3D, settings: Dictionary) -> void:
	var material := StandardMaterial3D.new()
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	material.vertex_color_use_as_albedo = true
	var mesh := SphereMesh.new()
	mesh.radial_segments = 8
	mesh.rings = 3
	mesh.radius = settings.size * 0.5
	mesh.height = settings.size
	mesh.material = material
	var emitter := CPUParticles3D.new()
	emitter.name = "Particles"
	emitter.mesh = mesh
	emitter.amount = settings.amount
	emitter.lifetime = settings.lifetime
	emitter.one_shot = not settings.loop
	emitter.explosiveness = 0.8 if emitter.one_shot else 0.0
	emitter.fixed_fps = 30
	emitter.direction = Vector3.UP
	emitter.spread = settings.spread
	emitter.initial_velocity_min = settings.speed * 0.8
	emitter.initial_velocity_max = settings.speed
	emitter.gravity = Vector3(0.0, settings.gravity_y, 0.0)
	emitter.local_coords = true
	emitter.color = Color(settings.color)
	emitter.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(emitter)

func _add_point_light(node: Node3D, settings: Dictionary) -> void:
	var light := OmniLight3D.new()
	light.name = "PointLight"
	light.light_color = Color(settings.color)
	light.light_energy = settings.energy
	light.omni_range = settings.range
	light.shadow_enabled = false
	node.add_child(light)

## Small editor-only wire bulb; the lighting itself has no rendered body.
func _add_point_light_marker(id: int, node: Node3D, active: bool) -> void:
	var material := StandardMaterial3D.new()
	material.albedo_color = Color("#ffc75b") if active else Color("#adb2c4")
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	var mesh := ImmediateMesh.new()
	mesh.surface_begin(Mesh.PRIMITIVE_LINES, material)
	var planes := [[Vector3.RIGHT, Vector3.UP], [Vector3.UP, Vector3.FORWARD], [Vector3.FORWARD, Vector3.RIGHT]]
	for plane: Array in planes:
		for i in range(12):
			var start := TAU * float(i) / 12.0
			var end := TAU * float(i + 1) / 12.0
			mesh.surface_add_vertex((plane[0] * cos(start) + plane[1] * sin(start)) * 0.23)
			mesh.surface_add_vertex((plane[0] * cos(end) + plane[1] * sin(end)) * 0.23)
	for direction: Vector3 in [Vector3.RIGHT, Vector3.LEFT, Vector3.UP, Vector3.DOWN, Vector3.FORWARD, Vector3.BACK]:
		mesh.surface_add_vertex(direction * 0.30)
		mesh.surface_add_vertex(direction * 0.42)
	mesh.surface_end()
	var marker := MeshInstance3D.new()
	marker.name = "LightMarker"
	marker.mesh = mesh
	marker.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(marker)
	_local_bounds[id] = AABB(Vector3.ONE * -0.43, Vector3.ONE * 0.86)
	_pick_regions[id] = [_local_bounds[id]]

## Unit wire box: its Node3D scale is the authored volume size in meters.
func _add_box_volume_marker(id: int, node: Node3D, shape: String, active: bool) -> void:
	var is_trigger := shape == "trigger_box"
	var active_color := Color("#c493ff") if is_trigger else Color("#79edcf")
	var name := "TriggerMarker" if is_trigger else "BoxColliderMarker"
	_add_box_wire(id, node, name, active_color if active else Color("#adb2c4"), 0.5)

func _add_physics_box_editor_shape(id: int, node: Node3D, active: bool) -> void:
	var material := StandardMaterial3D.new()
	material.albedo_color = Color("#626cdb") if active else Color("#777e95")
	material.roughness = 0.84
	var mesh := BoxMesh.new()
	mesh.size = Vector3.ONE
	mesh.material = material
	var body := MeshInstance3D.new()
	body.name = "PhysicsBodyShape"
	body.mesh = mesh
	node.add_child(body)
	# Small offset keeps coplanar outline edges visible without affecting hit bounds.
	_add_box_wire(id, node, "PhysicsBodyOutline", Color("#a4adff") if active else Color("#adb2c4"), 0.502)

func _add_box_wire(id: int, node: Node3D, marker_name: String, color: Color, half_size: float) -> void:
	var material := StandardMaterial3D.new()
	material.albedo_color = color
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	var mesh := ImmediateMesh.new()
	mesh.surface_begin(Mesh.PRIMITIVE_LINES, material)
	var corners := [
		Vector3(-0.5, -0.5, -0.5), Vector3(0.5, -0.5, -0.5), Vector3(0.5, 0.5, -0.5), Vector3(-0.5, 0.5, -0.5),
		Vector3(-0.5, -0.5, 0.5), Vector3(0.5, -0.5, 0.5), Vector3(0.5, 0.5, 0.5), Vector3(-0.5, 0.5, 0.5),
	]
	for index in [0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7]:
		mesh.surface_add_vertex(corners[index] * (2.0 * half_size))
	mesh.surface_end()
	var marker := MeshInstance3D.new()
	marker.name = marker_name
	marker.mesh = mesh
	marker.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(marker)
	_local_bounds[id] = AABB(Vector3.ONE * -0.5, Vector3.ONE)
	_pick_regions[id] = [_local_bounds[id]]

## The tip lies on the authored origin; duplicated perpendicular outlines
## keep the pin readable after orbiting the editor camera.
func _add_spawn_point_marker(id: int, node: Node3D, active: bool) -> void:
	var material := StandardMaterial3D.new()
	material.albedo_color = Color("#90e673") if active else Color("#adb2c4")
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	var mesh := ImmediateMesh.new()
	mesh.surface_begin(Mesh.PRIMITIVE_LINES, material)
	var outline := [
		Vector2(0.0, 0.0), Vector2(-0.21, 0.31), Vector2(-0.20, 0.48),
		Vector2(-0.12, 0.60), Vector2(0.0, 0.65), Vector2(0.12, 0.60),
		Vector2(0.20, 0.48), Vector2(0.21, 0.31),
	]
	for axis: Vector3 in [Vector3.RIGHT, Vector3.BACK]:
		for i in range(outline.size()):
			var from: Vector2 = outline[i]
			var to: Vector2 = outline[(i + 1) % outline.size()]
			mesh.surface_add_vertex(axis * from.x + Vector3.UP * from.y)
			mesh.surface_add_vertex(axis * to.x + Vector3.UP * to.y)
	mesh.surface_end()
	var marker := MeshInstance3D.new()
	marker.name = "SpawnPointMarker"
	marker.mesh = mesh
	marker.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(marker)
	_local_bounds[id] = AABB(Vector3(-0.24, -0.04, -0.24), Vector3(0.48, 0.73, 0.48))
	_pick_regions[id] = [_local_bounds[id]]

func _add_model(id: int, asset_id: Variant, parent: Node3D) -> bool:
	if not Graph.is_model_asset_id(asset_id):
		return _model_failed(id, "Referência de modelo GLB inválida.")
	if not _asset_resolver.is_valid():
		return _model_failed(id, "O projeto não forneceu acesso ao modelo GLB.")
	if _model_count >= MAX_VISIBLE_MODELS:
		return _model_failed(id, "Limite de modelos GLB visíveis na cena atingido.")
	if _asset_rejections.has(asset_id):
		return _model_failed(id, _asset_rejections[asset_id])

	var model: Node3D
	var regions: Array[AABB] = []
	if _model_prototypes.has(asset_id):
		var template: Dictionary = _model_prototypes[asset_id]
		var first: Node3D = template.node
		model = first.duplicate(0) as Node3D
		regions = template.regions
	else:
		if _model_prototypes.size() >= MAX_DISTINCT_MODELS:
			return _model_failed(id, "Limite de arquivos GLB visíveis na cena atingido.")
		var bytes: Variant = _asset_resolver.call(asset_id)
		if not bytes is PackedByteArray or bytes.is_empty():
			_asset_rejections[asset_id] = "Arquivo GLB não encontrado no projeto."
			return _model_failed(id, _asset_rejections[asset_id])
		if _model_source_bytes + bytes.size() > MAX_MODEL_SOURCE_BYTES:
			_asset_rejections[asset_id] = "Arquivos GLB visíveis excedem o espaço de renderização da cena."
			return _model_failed(id, _asset_rejections[asset_id])
		model = _model_loader.instantiate(bytes, asset_id)
		if model == null:
			_asset_rejections[asset_id] = _model_loader.last_error
			return _model_failed(id, _asset_rejections[asset_id])
		if not _collect_model_regions(model, Transform3D.IDENTITY, regions) or regions.is_empty():
			model.free()
			_asset_rejections[asset_id] = "Os limites geométricos do modelo GLB são inválidos."
			return _model_failed(id, _asset_rejections[asset_id])
		_model_source_bytes += bytes.size()
		_model_prototypes[asset_id] = {"node": model, "regions": regions}
	if model == null:
		return _model_failed(id, "Não foi possível instanciar o modelo GLB.")
	_model_count += 1
	model.name = "ImportedModel"
	parent.add_child(model)
	var combined := regions[0]
	var padded: Array[AABB] = []
	for bounds: AABB in regions:
		combined = combined.merge(bounds)
		# A planar triangle may have exactly zero thickness. Add a narrow
		# tolerance only to the picking slabs, not to the reported model size.
		padded.append(bounds.grow(0.0001))
	_local_bounds[id] = combined
	_pick_regions[id] = padded
	return true

func _collect_model_regions(node: Node3D, relative: Transform3D, out: Array[AABB]) -> bool:
	var transform_to_object := relative * node.transform
	if not transform_to_object.is_finite():
		return false
	if node is MeshInstance3D:
		var bounds: AABB = transform_to_object * node.get_aabb()
		if not bounds.position.is_finite() or not bounds.end.is_finite() or bounds.size.x < 0.0 or bounds.size.y < 0.0 or bounds.size.z < 0.0:
			return false
		var extent := bounds.position.abs().max(bounds.end.abs())
		if maxf(extent.x, maxf(extent.y, extent.z)) > 10000.0:
			return false
		out.append(bounds)
	for child: Node in node.get_children():
		if not child is Node3D or not _collect_model_regions(child, transform_to_object, out):
			return false
	return true

func _model_failed(id: int, message: String) -> bool:
	_model_errors[id] = message
	return false

func _axes(values: Array) -> Vector3:
	return Vector3(values[0], values[1], values[2])

func _shape_mesh(shape: String) -> PrimitiveMesh:
	if _meshes.has(shape):
		return _meshes[shape]
	var mesh: PrimitiveMesh
	match shape:
		"ramp", "triangular_prism":
			var prism := PrismMesh.new()
			prism.left_to_right = 0.0 if shape == "ramp" else 0.5
			prism.size = HALF_EXTENTS[shape] * 2.0
			mesh = prism
		"sphere", "hemisphere":
			var sphere := SphereMesh.new()
			sphere.is_hemisphere = shape == "hemisphere"
			sphere.radius = 0.5
			sphere.height = 1.0
			sphere.radial_segments = 24
			sphere.rings = 12
			mesh = sphere
		"capsule", "character":
			var capsule := CapsuleMesh.new()
			capsule.radius = HALF_EXTENTS[shape].x
			capsule.height = HALF_EXTENTS[shape].y * 2.0
			capsule.radial_segments = 24
			capsule.rings = 12
			mesh = capsule
		"torus":
			var torus := TorusMesh.new()
			torus.inner_radius = 0.20
			torus.outer_radius = 0.50
			torus.rings = 24
			torus.ring_segments = 12
			mesh = torus
		"cylinder", "cone", "pyramid":
			var cylinder := CylinderMesh.new()
			cylinder.top_radius = 0.5 if shape == "cylinder" else 0.0
			cylinder.bottom_radius = 0.5
			cylinder.height = 1.0
			cylinder.radial_segments = 4 if shape == "pyramid" else 24
			mesh = cylinder
		_:
			var box := BoxMesh.new()
			box.size = HALF_EXTENTS[shape] * 2.0
			mesh = box
	var material := StandardMaterial3D.new()
	material.albedo_color = COLORS[shape]
	material.roughness = 0.84
	mesh.material = material
	_meshes[shape] = mesh
	return mesh

func _create_axes(directions: Array, resize: bool) -> ImmediateMesh:
	var material := StandardMaterial3D.new()
	material.vertex_color_use_as_albedo = true
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	material.no_depth_test = true
	var axes := ImmediateMesh.new()
	axes.surface_begin(Mesh.PRIMITIVE_LINES, material)
	var colors := [Color("#ff727d"), Color("#7dea92"), Color("#72bcff")]
	for i in range(3):
		axes.surface_set_color(colors[i])
		var direction: Vector3 = directions[i]
		var sideways: Vector3 = directions[(i + 1) % 3]
		var end := direction * HANDLE_LENGTH
		var neck := direction * 0.86
		axes.surface_add_vertex(Vector3.ZERO)
		axes.surface_add_vertex(end)
		if resize:
			# Wire cubes distinguish the scale tips from position arrows at any angle.
			var corners := [Vector3(-1, -1, -1), Vector3(1, -1, -1), Vector3(1, 1, -1), Vector3(-1, 1, -1),
				Vector3(-1, -1, 1), Vector3(1, -1, 1), Vector3(1, 1, 1), Vector3(-1, 1, 1)]
			for index in [0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7]:
				axes.surface_add_vertex(end + corners[index] * 0.11)
		else:
			for sign_value in [-1.0, 1.0]:
				axes.surface_add_vertex(end)
				axes.surface_add_vertex(neck + sideways * sign_value * 0.13)
	axes.surface_end()
	return axes

## The ray parameter is in world units despite a nonuniform local transform.
func _intersect_triangles(origin: Vector3, direction: Vector3, limit: float, faces: PackedVector3Array) -> float:
	var direction_length_squared := direction.length_squared()
	if direction_length_squared == 0.0:
		return -1.0
	var end := origin + direction * limit
	var best := INF
	for i in range(0, faces.size(), 3):
		var hit: Variant = Geometry3D.segment_intersects_triangle(origin, end, faces[i], faces[i + 1], faces[i + 2])
		if hit is Vector3:
			var delta: Vector3 = hit - origin
			best = minf(best, delta.dot(direction) / direction_length_squared)
	return maxf(0.0, best) if is_finite(best) else -1.0

## Slab intersection against one node-local bounding volume.
func _intersect_bounds(origin: Vector3, direction: Vector3, bounds: AABB) -> float:
	var entry := 0.0
	var exit := INF
	for axis in range(3):
		if direction[axis] == 0.0:
			if origin[axis] < bounds.position[axis] or origin[axis] > bounds.end[axis]:
				return -1.0
			continue
		var a: float = (bounds.position[axis] - origin[axis]) / direction[axis]
		var b: float = (bounds.end[axis] - origin[axis]) / direction[axis]
		entry = maxf(entry, minf(a, b))
		exit = minf(exit, maxf(a, b))
		if exit < entry:
			return -1.0
	return entry
