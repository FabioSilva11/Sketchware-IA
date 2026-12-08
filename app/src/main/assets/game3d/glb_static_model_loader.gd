extends RefCounted
## Static mesh importer for the editor/runtime. Never call GLTFDocument's file
## importer on project data: the native store supplies verified bytes and an ID.
## Instantiation returns detached nodes; mesh/material resources are shared and
## must be treated read-only. Free instances separately from this small LRU.

const MAX_FILE := 8 * 1024 * 1024
const MAX_JSON := 512 * 1024
const MAX_NODES := 128
const MAX_VERTICES := 80000
const MAX_INDICES := 480000
const MAX_IMAGE_EDGE := 2048
const MAX_IMAGE_BYTES := 16 * 1024 * 1024
const CACHE_ENTRIES := 3
const CACHE_BYTES := 16 * 1024 * 1024
const MAX_BINARY_VALUES := 3 * 1024 * 1024
const ROOT_FIELDS := ["asset", "scene", "scenes", "nodes", "meshes", "accessors", "bufferViews",
	"buffers", "materials", "textures", "images", "samplers", "extras", "extensions", "extensionsUsed", "extensionsRequired"]
const WIDTH := {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}
const COMPONENT_SIZE := {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}
const SEMANTICS := {"POSITION": [3], "NORMAL": [3], "TANGENT": [4], "TEXCOORD_0": [2],
	"TEXCOORD_1": [2], "COLOR_0": [3, 4], "COLOR_1": [3, 4]}

var last_error := ""
var _cache: Dictionary = {}
var _lru: Array[String] = []
var _cache_bytes := 0

func content_id(bytes: PackedByteArray) -> String:
	var hash := HashingContext.new()
	if hash.start(HashingContext.HASH_SHA256) != OK or hash.update(bytes) != OK:
		return ""
	return hash.finish().hex_encode()

func instantiate(bytes: PackedByteArray, expected_id: String = "") -> Node3D:
	last_error = ""
	if bytes.size() < 28 or bytes.size() > MAX_FILE:
		return _reject("GLB vazio ou maior que 8 MiB.")
	var key := content_id(bytes)
	if key.is_empty() or (not expected_id.is_empty() and expected_id != key):
		return _reject("O conteúdo não corresponde ao identificador do modelo.")
	if _cache.has(key):
		_touch(key)
		return _cache[key].scene.instantiate() as Node3D
	if not _validate_glb(bytes):
		return null

	var document := GLTFDocument.new()
	var state := GLTFState.new()
	state.handle_binary_image = GLTFState.HANDLE_BINARY_EMBED_AS_UNCOMPRESSED
	# An empty base path is safe because our profile rejects ALL URI keys and
	# nonempty extension declarations before reaching the engine importer.
	if document.append_from_buffer(bytes, "", state) != OK:
		return _reject("O Godot não conseguiu importar a geometria GLB.")
	var node: Node = document.generate_scene(state)
	if not node is Node3D:
		if is_instance_valid(node):
			node.free()
		return _reject("O GLB não gerou uma cena 3D.")
	var meshes := node.find_children("*", "MeshInstance3D", true, false)
	if node is MeshInstance3D:
		meshes.append(node)
	if meshes.is_empty():
		node.free()
		return _reject("O GLB não contém geometria na cena ativa.")
	for item: MeshInstance3D in meshes:
		if item.mesh == null or item.mesh.get_surface_count() == 0:
			node.free()
			return _reject("O GLB gerou uma malha vazia.")

	var packed := PackedScene.new()
	_adopt(node, node)
	if packed.pack(node) != OK:
		node.free()
		return _reject("Não foi possível preparar o modelo para exibição.")
	node.free()
	_cache[key] = {"scene": packed, "bytes": bytes.size()}
	_cache_bytes += bytes.size()
	_touch(key)
	while _lru.size() > CACHE_ENTRIES or _cache_bytes > CACHE_BYTES:
		var remove_key: String = _lru.pop_front()
		_cache_bytes -= _cache[remove_key].bytes
		_cache.erase(remove_key)
	return packed.instantiate() as Node3D

func clear_cache() -> void:
	_cache.clear()
	_lru.clear()
	_cache_bytes = 0

func cache_size() -> int:
	return _cache.size()

func _touch(key: String) -> void:
	_lru.erase(key)
	_lru.append(key)

func _adopt(node: Node, owner_node: Node) -> void:
	for child: Node in node.get_children():
		child.owner = owner_node
		_adopt(child, owner_node)

func _reject(message: String) -> Node3D:
	last_error = message
	return null

func _invalid(message: String) -> bool:
	last_error = message
	return false

func _validate_glb(bytes: PackedByteArray) -> bool:
	if bytes.decode_u32(0) != 0x46546c67 or bytes.decode_u32(4) != 2 or bytes.decode_u32(8) != bytes.size():
		return _invalid("Cabeçalho GLB 2 inválido.")
	var size := bytes.decode_u32(12)
	var end := 20 + size
	if size < 2 or size > MAX_JSON or size % 4 != 0 or end + 8 > bytes.size() or bytes.decode_u32(16) != 0x4e4f534a:
		return _invalid("Trecho JSON do GLB inválido.")
	var bin_length := bytes.decode_u32(end)
	var bin_start := end + 8
	if bytes.decode_u32(end + 4) != 0x004e4942 or bin_length < 4 or bin_length % 4 != 0 or bin_start + bin_length != bytes.size():
		return _invalid("GLB precisa de um único buffer binário interno.")
	var json_bytes := bytes.slice(20, end)
	var source := json_bytes.get_string_from_utf8()
	var parser := JSON.new()
	if source.to_utf8_buffer() != json_bytes or parser.parse(source) != OK or not parser.data is Dictionary:
		return _invalid("JSON do GLB inválido.")
	var doc: Dictionary = parser.data
	var asset: Variant = doc.get("asset")
	if not asset is Dictionary or asset.get("version") != "2.0" or not _embedded(doc, 0):
		return _invalid("GLB precisa ser estático, autossuficiente e sem extensões.")
	for field: String in doc:
		if field not in ROOT_FIELDS:
			return _invalid("Recurso GLB não disponível: " + field)

	var buffers: Variant = doc.get("buffers")
	if not buffers is Array or buffers.size() != 1 or not buffers[0] is Dictionary:
		return _invalid("Modelo deve declarar um único buffer interno.")
	var count: Variant = buffers[0].get("byteLength")
	if not _integer(count, bin_length - 3, bin_length):
		return _invalid("Buffer GLB declarado fora dos limites.")
	var views := _make_views(doc.get("bufferViews"), int(count))
	if views.is_empty():
		return _invalid("Segmentos binários do GLB inválidos.")
	var accessors := _make_accessors(doc.get("accessors"), views, bytes, bin_start)
	if accessors.is_empty():
		return _invalid("Atributos de geometria GLB inválidos ou excedem o limite.")
	if not _validate_images(doc, views, bytes, bin_start):
		return _invalid("Texturas GLB inválidas ou acima do limite.")
	if not _validate_meshes(doc, accessors, bytes):
		return _invalid("Apenas modelos estáticos com triângulos válidos são aceitos.")
	if not _validate_nodes(doc):
		return _invalid("Hierarquia GLB inválida ou acima do limite.")
	return true

## Traverse JSON with bounded depth; no extension hooks/URIs can
## reach the engine, even through a nested material, image or extras block.
func _embedded(value: Variant, depth: int) -> bool:
	if depth > 24:
		return false
	if value is Dictionary:
		for key: String in value:
			if key == "uri":
				return false
			if key in ["extensions", "extensionsUsed", "extensionsRequired"]:
				var extension: Variant = value[key]
				if (not extension is Array and not extension is Dictionary) or not extension.is_empty():
					return false
			if not _embedded(value[key], depth + 1):
				return false
	elif value is Array:
		for entry: Variant in value:
			if not _embedded(entry, depth + 1):
				return false
	return true

func _integer(value: Variant, lo: int, hi: int) -> bool:
	return (value is int or value is float) and is_finite(float(value)) and value >= lo and value <= hi and floorf(float(value)) == value

func _make_views(raw: Variant, max_bytes: int) -> Array:
	if not raw is Array or raw.is_empty() or raw.size() > 512:
		return []
	var result := []
	for view: Variant in raw:
		if not view is Dictionary or view.get("buffer") != 0:
			return []
		var offset: Variant = view.get("byteOffset", 0)
		var length: Variant = view.get("byteLength")
		var stride: Variant = view.get("byteStride", 0)
		if not _integer(offset, 0, max_bytes) or not _integer(length, 1, max_bytes - int(offset)):
			return []
		if stride != 0 and (not _integer(stride, 4, 252) or int(stride) % 4 != 0):
			return []
		result.append({"offset": int(offset), "length": int(length), "stride": int(stride)})
	return result

func _make_accessors(raw: Variant, views: Array, bytes: PackedByteArray, bin_start: int) -> Array:
	if not raw is Array or raw.is_empty() or raw.size() > 256:
		return []
	var result := []
	var value_count := 0
	for accessor: Variant in raw:
		if not accessor is Dictionary or accessor.has("sparse") or not _integer(accessor.get("bufferView"), 0, views.size() - 1):
			return []
		var view: Dictionary = views[int(accessor.bufferView)]
		var offset: Variant = accessor.get("byteOffset", 0)
		var count: Variant = accessor.get("count")
		var comp: Variant = accessor.get("componentType")
		if not _integer(offset, 0, view.length) or not _integer(count, 1, MAX_INDICES) or not _integer(comp, 5120, 5126):
			return []
		var component: int = COMPONENT_SIZE.get(int(comp), 0)
		var width: int = WIDTH.get(accessor.get("type"), 0)
		var total := component * width
		if total == 0 or (view.offset + int(offset)) % component != 0:
			return []
		var stride: int = view.stride if view.stride != 0 else total
		if stride < total or int(offset) + (int(count) - 1) * stride + total > view.length:
			return []
		value_count += int(count) * width
		if value_count > MAX_BINARY_VALUES:
			return []
		var address: int = bin_start + view.offset + int(offset)
		if int(comp) == 5126:
			for index in range(int(count)):
				for axis in range(width):
					var value := bytes.decode_float(address + index * stride + axis * 4)
					if not is_finite(value) or absf(value) > 10000.0:
						return []
		result.append({"count": int(count), "comp": int(comp), "width": width, "address": address, "stride": stride})
	return result

func _validate_meshes(doc: Dictionary, accessors: Array, bytes: PackedByteArray) -> bool:
	var meshes: Variant = doc.get("meshes")
	var materials: Variant = doc.get("materials", [])
	if not meshes is Array or meshes.is_empty() or meshes.size() > MAX_NODES or not materials is Array or materials.size() > 128:
		return false
	for material: Variant in materials:
		if not material is Dictionary:
			return false
	var vertex_count := 0
	var index_count := 0
	var primitives_count := 0
	for mesh: Variant in meshes:
		if not mesh is Dictionary or mesh.has("weights") or not mesh.get("primitives") is Array or mesh.primitives.is_empty():
			return false
		for primitive: Variant in mesh.primitives:
			primitives_count += 1
			if primitives_count > 256 or not primitive is Dictionary or primitive.get("mode", 4) != 4 or primitive.has("targets"):
				return false
			if primitive.has("material") and not _integer(primitive.material, 0, materials.size() - 1):
				return false
			var attributes: Variant = primitive.get("attributes")
			if not attributes is Dictionary or not _integer(attributes.get("POSITION"), 0, accessors.size() - 1):
				return false
			var positions: Dictionary = accessors[int(attributes.POSITION)]
			vertex_count += positions.count
			if positions.comp != 5126 or positions.width != 3 or vertex_count > MAX_VERTICES:
				return false
			for key: String in attributes:
				if not SEMANTICS.has(key) or not _integer(attributes[key], 0, accessors.size() - 1):
					return false
				var attr: Dictionary = accessors[int(attributes[key])]
				if attr.count != positions.count or attr.width not in SEMANTICS[key]:
					return false
			if primitive.has("indices"):
				if not _integer(primitive.indices, 0, accessors.size() - 1):
					return false
				var indices: Dictionary = accessors[int(primitive.indices)]
				index_count += indices.count
				if indices.width != 1 or indices.comp not in [5121, 5123, 5125] or indices.count % 3 != 0 or index_count > MAX_INDICES:
					return false
				for i in range(indices.count):
					var ptr: int = indices.address + i * indices.stride
					var index := bytes.decode_u8(ptr) if indices.comp == 5121 else (bytes.decode_u16(ptr) if indices.comp == 5123 else bytes.decode_u32(ptr))
					if index >= positions.count:
						return false
			elif positions.count % 3 != 0:
				return false
	return primitives_count > 0

func _validate_nodes(doc: Dictionary) -> bool:
	var nodes: Variant = doc.get("nodes")
	var scenes: Variant = doc.get("scenes")
	var default_scene: Variant = doc.get("scene", 0)
	if not nodes is Array or nodes.is_empty() or nodes.size() > MAX_NODES or not scenes is Array or scenes.is_empty() or scenes.size() > 16 or not _integer(default_scene, 0, scenes.size() - 1):
		return false
	var parents := {}
	for i in range(nodes.size()):
		var node: Variant = nodes[i]
		if not node is Dictionary or node.has("skin") or node.has("camera") or node.has("weights"):
			return false
		if node.has("mesh") and not _integer(node.mesh, 0, doc.meshes.size() - 1):
			return false
		if not _valid_transforms(node):
			return false
		var children: Variant = node.get("children", [])
		if not children is Array or children.size() > MAX_NODES:
			return false
		for child: Variant in children:
			if not _integer(child, 0, nodes.size() - 1) or parents.has(int(child)):
				return false
			parents[int(child)] = i
	for i in range(nodes.size()):
		var cursor := i
		var depth := 0
		while parents.has(cursor):
			depth += 1
			if depth > 16:
				return false
			cursor = parents[cursor]
	for scene: Variant in scenes:
		if not scene is Dictionary:
			return false
		var roots: Variant = scene.get("nodes", [])
		if not roots is Array or roots.size() > MAX_NODES:
			return false
		var seen := {}
		for id: Variant in roots:
			if not _integer(id, 0, nodes.size() - 1) or parents.has(int(id)) or seen.has(int(id)):
				return false
			seen[int(id)] = true
	return true

func _valid_transforms(node: Dictionary) -> bool:
	if node.has("matrix") and (node.has("translation") or node.has("rotation") or node.has("scale")):
		return false
	for name: String in ["matrix", "translation", "rotation", "scale"]:
		if not node.has(name):
			continue
		var values: Variant = node[name]
		var length := 16 if name == "matrix" else (4 if name == "rotation" else 3)
		if not values is Array or values.size() != length:
			return false
		for value: Variant in values:
			if (not value is int and not value is float) or not is_finite(float(value)) or absf(float(value)) > 1000.0:
				return false
		if name == "rotation":
			var sum := 0.0
			for value: Variant in values:
				sum += float(value) * float(value)
			if absf(sum - 1.0) > 0.01:
				return false
	return true

func _validate_images(doc: Dictionary, views: Array, bytes: PackedByteArray, bin_start: int) -> bool:
	var images: Variant = doc.get("images", [])
	var textures: Variant = doc.get("textures", [])
	var samplers: Variant = doc.get("samplers", [])
	if not images is Array or not textures is Array or not samplers is Array or images.size() > 16 or textures.size() > 32 or samplers.size() > 32:
		return false
	for sampler: Variant in samplers:
		if not sampler is Dictionary:
			return false
	for texture: Variant in textures:
		if not texture is Dictionary or not _integer(texture.get("source"), 0, images.size() - 1):
			return false
		if texture.has("sampler") and not _integer(texture.sampler, 0, samplers.size() - 1):
			return false
	var total := 0
	for image: Variant in images:
		if not image is Dictionary or not _integer(image.get("bufferView"), 0, views.size() - 1):
			return false
		var view: Dictionary = views[int(image.bufferView)]
		var at: int = bin_start + view.offset
		var dimensions := Vector2i.ZERO
		match image.get("mimeType"):
			"image/png": dimensions = _png_size(bytes, at, view.length)
			"image/jpeg": dimensions = _jpeg_size(bytes, at, view.length)
		if dimensions.x <= 0 or dimensions.y <= 0 or dimensions.x > MAX_IMAGE_EDGE or dimensions.y > MAX_IMAGE_EDGE:
			return false
		var bytes_per_pixel := 8 if image.get("mimeType") == "image/png" and bytes[at + 24] == 16 else 4
		total += dimensions.x * dimensions.y * bytes_per_pixel
		if total > MAX_IMAGE_BYTES:
			return false
	return true

func _png_size(bytes: PackedByteArray, at: int, size: int) -> Vector2i:
	if size < 33 or bytes.slice(at, at + 8) != PackedByteArray([137, 80, 78, 71, 13, 10, 26, 10]):
		return Vector2i.ZERO
	if _be32(bytes, at + 8) != 13 or bytes.slice(at + 12, at + 16).get_string_from_ascii() != "IHDR":
		return Vector2i.ZERO
	return Vector2i(_be32(bytes, at + 16), _be32(bytes, at + 20))

func _jpeg_size(bytes: PackedByteArray, at: int, size: int) -> Vector2i:
	var end := at + size
	if size < 4 or bytes[at] != 0xff or bytes[at + 1] != 0xd8:
		return Vector2i.ZERO
	var pos := at + 2
	while pos + 4 <= end and bytes[pos] == 0xff:
		while pos + 1 < end and bytes[pos + 1] == 0xff:
			pos += 1
		if pos + 4 > end:
			break
		var marker: int = bytes[pos + 1]
		var length := bytes[pos + 2] * 256 + bytes[pos + 3]
		if marker in [0x00, 0xd9, 0xda] or length < 2 or pos + 2 + length > end:
			break
		if marker in [0xc0, 0xc1, 0xc2]:
			if length < 8 or bytes[pos + 4] != 8:
				break
			return Vector2i(bytes[pos + 7] * 256 + bytes[pos + 8], bytes[pos + 5] * 256 + bytes[pos + 6])
		pos += 2 + length
	return Vector2i.ZERO

func _be32(bytes: PackedByteArray, at: int) -> int:
	return (bytes[at] << 24) | (bytes[at + 1] << 16) | (bytes[at + 2] << 8) | bytes[at + 3]
