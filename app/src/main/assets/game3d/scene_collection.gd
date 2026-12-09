extends RefCounted
## Atomic project envelope for scene documents. A scene-scoped object ID is not a global ID.
const Graph = preload("scene_graph.gd")
const BlockProgram = preload("scene_block_program.gd")
const FORMAT := "sketchware-scene-collection"
const VERSION := 1
const MAX_SCENES := 32
const MAX_NAME := 64
const MAX_ID := 2147483647
const FILE_LIMIT := 8 * 1024 * 1024

var _current := {"format":FORMAT, "version":VERSION, "next_id":1, "initial_id":0, "scenes":[]}

func snapshot() -> Dictionary:
	return _current.duplicate(true)

func initial_id() -> int:
	return _current.initial_id

func list_scenes() -> Array:
	var result := []
	for scene: Dictionary in _current.scenes:
		result.append({"id":scene.id,"name":scene.name})
	return result

func read_scene(id: int) -> Dictionary:
	var index := _find(id)
	return {} if index < 0 else _current.scenes[index].document.duplicate(true)

func from_single(name: String, scene: RefCounted) -> bool:
	if not scene is Graph or not _valid_name(name.strip_edges()):
		return false
	return load_snapshot({"format":FORMAT,"version":VERSION,"next_id":2,"initial_id":1,
		"scenes":[{"id":1,"name":name.strip_edges(),"document":scene.snapshot()}]})

func create(name: String) -> int:
	var graph := Graph.new()
	return _append(name, graph.snapshot())

func duplicate(source: int, name: String) -> int:
	var document := read_scene(source)
	return 0 if document.is_empty() else _append(name, document)

func rename(id: int, requested: String) -> bool:
	var index := _find(id)
	var label := requested.strip_edges()
	if index < 0 or not _valid_name(label) or not _unique_name(label, id):
		return false
	_current.scenes[index].name = label
	return true

func replace_scene(id: int, document: Dictionary) -> bool:
	var index := _find(id)
	if index < 0:
		return false
	var validated := _validated_graph(document)
	if validated.is_empty() or not _valid_scene_destinations(validated, id, _scene_ids()):
		return false
	_current.scenes[index].document = validated
	return true

func make_initial(id: int) -> bool:
	if _find(id) < 0:
		return false
	_current.initial_id = id
	return true

func delete_scene(id: int) -> bool:
	var index := _find(id)
	if index < 0 or _current.scenes.size() <= 1:
		return false
	for scene: Dictionary in _current.scenes:
		if scene.id != id and BlockProgram.scene_destinations(scene.document.get("program", {})).has(id):
			return false
	_current.scenes.remove_at(index)
	if _current.initial_id == id:
		_current.initial_id = _current.scenes[0].id
	return true

func load_snapshot(value: Variant) -> bool:
	if not value is Dictionary or value.size() != 5 or value.get("format") != FORMAT or value.get("version") != VERSION:
		return false
	var next: Variant = value.get("next_id")
	var initial: Variant = value.get("initial_id")
	var scenes: Variant = value.get("scenes")
	if not _integer(next, 2, MAX_ID + 1) or not _integer(initial, 1, int(next) - 1):
		return false
	if not scenes is Array or scenes.is_empty() or scenes.size() > MAX_SCENES:
		return false
	var accepted: Array = []
	var ids := {}
	var names := {}
	for scene: Variant in scenes:
		if not scene is Dictionary or scene.size() != 3:
			return false
		var id: Variant = scene.get("id")
		var label: Variant = scene.get("name")
		if not _integer(id, 1, int(next) - 1) or not label is String or not _valid_name(label):
			return false
		if ids.has(int(id)) or names.has(label.to_lower()):
			return false
		var doc := _validated_graph(scene.get("document"))
		if doc.is_empty():
			return false
		ids[int(id)] = true
		names[label.to_lower()] = true
		accepted.append({"id":int(id),"name":label,"document":doc})
	if not ids.has(int(initial)):
		return false
	for scene: Dictionary in accepted:
		if not _valid_scene_destinations(scene.document, scene.id, ids):
			return false
	_current = {"format":FORMAT, "version":VERSION, "next_id":int(next), "initial_id":int(initial), "scenes":accepted}
	return true

func open(path: String) -> bool:
	var file := FileAccess.open(path, FileAccess.READ)
	if file == null:
		return false
	var length := file.get_length()
	if length < 2 or length > FILE_LIMIT:
		file.close()
		return false
	var bytes := file.get_buffer(length)
	file.close()
	if bytes.size() != length:
		return false
	var text := bytes.get_string_from_utf8()
	if text.to_utf8_buffer() != bytes:
		return false
	var json := JSON.new()
	return json.parse(text) == OK and load_snapshot(json.data)

func save(path: String) -> bool:
	if path.is_empty() or _current.scenes.is_empty():
		return false
	var content := JSON.stringify(_current, "", true, true).to_utf8_buffer()
	if content.size() > FILE_LIMIT:
		return false
	var tmp := path + ".%s.%s.tmp" % [Time.get_ticks_usec(), randi()]
	var file := FileAccess.open(tmp, FileAccess.WRITE)
	if file == null:
		return false
	file.store_buffer(content)
	file.flush()
	var result := file.get_error()
	file.close()
	if result == OK:
		result = DirAccess.rename_absolute(tmp, path)
	if result != OK:
		DirAccess.remove_absolute(tmp)
	return result == OK

func _append(requested: String, document: Dictionary) -> int:
	var id: int = _current.next_id
	var name := requested.strip_edges()
	if id > MAX_ID or _current.scenes.size() >= MAX_SCENES or not _valid_name(name) or not _unique_name(name):
		return 0
	_current.scenes.append({"id":id,"name":name,"document":document})
	_current.next_id += 1
	if _current.initial_id == 0:
		_current.initial_id = id
	return id

func _scene_ids() -> Dictionary:
	var ids := {}
	for scene: Dictionary in _current.scenes:
		ids[scene.id] = true
	return ids

func _valid_scene_destinations(document: Dictionary, owner_id: int, ids: Dictionary) -> bool:
	for id: int in BlockProgram.scene_destinations(document.get("program", {})):
		if id == owner_id or not ids.has(id):
			return false
	return true

func _find(id: int) -> int:
	for i in range(_current.scenes.size()):
		if _current.scenes[i].id == id:
			return i
	return -1

func _unique_name(label: String, except := 0) -> bool:
	for scene: Dictionary in _current.scenes:
		if scene.id != except and scene.name.nocasecmp_to(label) == 0:
			return false
	return true

func _valid_name(label: String) -> bool:
	if label.is_empty() or label.length() > MAX_NAME or label.strip_edges() != label:
		return false
	for i in range(label.length()):
		if label.unicode_at(i) < 32 or label.unicode_at(i) == 127:
			return false
	return true

func _integer(n: Variant, lo: int, hi: int) -> bool:
	return (n is float or n is int) and is_finite(float(n)) and floorf(float(n)) == float(n) and n >= lo and n <= hi

func _validated_graph(doc: Variant) -> Dictionary:
	var validator := Graph.new()
	return validator.snapshot() if validator.load_snapshot(doc) else {}
