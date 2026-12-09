extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const Program = preload("res://game3d/scene_block_program.gd")

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var errors := 0
	var doc := Graph.new()
	var renderer := Renderer.new()
	var scene := Node3D.new()
	root.add_child(scene)
	for shape: String in ["ramp", "triangular_prism", "hemisphere", "group"]:
		var id := doc.add_object_at(shape, Vector3(doc.objects().size() * 3.0, 0, 0))
		if id <= 0:
			printerr("Shape unavailable: ", shape)
			errors += 1
	renderer.rebuild(scene, doc.objects())
	for record: Dictionary in doc.objects():
		var node: Node3D = renderer.get_node(record.id)
		if node == null:
			printerr("Missing node: ", record.shape)
			errors += 1
			continue
		var visual := node.get_node_or_null("Shape") as MeshInstance3D
		if record.shape == "group":
			if visual:
				errors += 1
		elif visual == null or visual.mesh.create_convex_shape().points.size() < 4:
			errors += 1
	var p := Program.new()
	var expr := op("divide", [op("multiply", [n(2), op("subtract", [n(10), n(1)])]), n(3)])
	var condition := op("and", [op("greater_than", [expr, n(5)]), op("not", [op("or", [
			op("equal", [expr, n(7)]), op("less_than", [expr, n(0)])])])])
	var block := op("if", [condition])
	block.body = [op("set_var", ["value", expr])]
	var program := {"start": [block], "update": [op("set_var", ["value", n(10)]),
			op("set_var", ["value", op("divide", [n(1), n(0)])])]}
	if not p.configure(program, func(_id: int) -> Node3D: return scene) or not p.run_event("start") or p.get_variable("value") != 6:
		printerr("Expanded operators did not evaluate: ", p.last_error)
		errors += 1
	elif p.run_event("update") or p.get_variable("value") != 6 or not p.last_error.contains("zero"):
		printerr("Division by zero did not roll back the event.")
		errors += 1
	if errors == 0:
		print("PASS: all four palette entries load; new numeric/Boolean operators evaluate; division by zero rolls back.")
	quit(1 if errors else 0)

func op(name: String, args: Array) -> Dictionary:
	return {"op": name, "args": args}

func n(value: float) -> Dictionary:
	return op("number", [value])
