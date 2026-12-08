extends RefCounted
## Renders validated SceneGraph records in the editor only. All transforms are
## local, rotations use degrees, and IDs remain independent of node paths.

const ModelLoader = preload("glb_static_model_loader.gd")
const Graph = preload("scene_graph.gd")
const MAX_VISIBLE_MODELS := 24
const MAX_DISTINCT_MODELS := 8
const MAX_MODEL_SOURCE_BYTES := 24 * 1024 * 1024

const COLORS := {
	"capsule": Color("#9c92ff"), "plane": Color("#5492b8"), "cone": Color("#e0b059"),
	"pyramid": Color("#d991b6"), "torus": Color("#dc7d6d"),
	"cube": Color("#638afa"), "sphere": Color("#d674ff"),
	"cylinder": Color("#50c7bd"), "platform": Color("#ffb368"),
}
const HALF_EXTENTS := {
	"capsule": Vector3(0.36, 0.70, 0.36), "plane": Vector3(0.75, 0.025, 0.75),
	"cone": Vector3(0.5, 0.5, 0.5), "pyramid": Vector3(0.5, 0.5, 0.5),
	"torus": Vector3(0.5, 0.15, 0.5),
	"cube": Vector3(0.5, 0.5, 0.5), "sphere": Vector3(0.5, 0.5, 0.5),
	"cylinder": Vector3(0.5, 0.5, 0.5), "platform": Vector3(0.75, 0.1, 0.75),
}
const HIT_TOLERANCE := 0.000001

var selected_id: int:
	get:
		return _selected_id

var _selected_id := 0
var _container: Node3D
var _selection_mesh: MeshInstance3D
var _nodes: Dictionary = {}
var _pickable: Dictionary = {}
var _meshes: Dictionary = {}
var _pick_regions: Dictionary = {}
var _local_bounds: Dictionary = {}
var _model_errors: Dictionary = {}
var _asset_resolver: Callable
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
	var selection_to_keep := _selected_id
	if is_instance_valid(_container):
		_container.free()
	_nodes.clear()
	_pick_regions.clear()
	_local_bounds.clear()
	_pickable.clear()
	_model_errors.clear()
	_model_prototypes.clear()
	_asset_rejections.clear()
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
	_selection_mesh.mesh = _create_axes()
	_selection_mesh.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	node.add_child(_selection_mesh)
	_selection_mesh.top_level = true
	_selection_mesh.global_transform = Transform3D(Basis.IDENTITY, node.global_position)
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
		if id <= 0 or _nodes.has(id) or (shape not in ["group", "model"] and not HALF_EXTENTS.has(shape)):
			continue
		var node := Node3D.new()
		node.name = "Object_%d" % id
		node.position = _axes(record.position)
		node.rotation_degrees = _axes(record.rotation)
		node.scale = _axes(record.scale)
		node.visible = record.active and record.visible
		parent.add_child(node)
		_nodes[id] = node
		var shown: bool = parent_shown and node.visible
		var locked: bool = parent_locked or record.locked
		_pickable[id] = shown and not locked
		if shape == "model":
			var loaded := shown and _add_model(id, record.get("asset_id"), node)
			_pickable[id] = loaded and not locked
		elif shape != "group":
			var instance := MeshInstance3D.new()
			instance.name = "Shape"
			instance.mesh = _shape_mesh(shape)
			node.add_child(instance)
			var half: Vector3 = HALF_EXTENTS[shape]
			_local_bounds[id] = AABB(-half, half * 2.0)
			_pick_regions[id] = [_local_bounds[id]]
		_add_children(node, id, children, shown, locked)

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
		"sphere":
			var sphere := SphereMesh.new()
			sphere.radius = 0.5
			sphere.height = 1.0
			sphere.radial_segments = 24
			sphere.rings = 12
			mesh = sphere
		"capsule":
			var capsule := CapsuleMesh.new()
			capsule.radius = 0.36
			capsule.height = 1.40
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

func _create_axes() -> ImmediateMesh:
	var material := StandardMaterial3D.new()
	material.vertex_color_use_as_albedo = true
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	material.no_depth_test = true
	var axes := ImmediateMesh.new()
	axes.surface_begin(Mesh.PRIMITIVE_LINES, material)
	var directions := [Vector3.RIGHT, Vector3.UP, Vector3.BACK]
	var colors := [Color("#ff727d"), Color("#7dea92"), Color("#72bcff")]
	for i in range(3):
		axes.surface_set_color(colors[i])
		var direction: Vector3 = directions[i]
		var sideways: Vector3 = directions[(i + 1) % 3]
		var end := direction * 1.1
		var neck := direction * 0.86
		axes.surface_add_vertex(Vector3.ZERO)
		axes.surface_add_vertex(end)
		for sign_value in [-1.0, 1.0]:
			axes.surface_add_vertex(end)
			axes.surface_add_vertex(neck + sideways * sign_value * 0.13)
	axes.surface_end()
	return axes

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
