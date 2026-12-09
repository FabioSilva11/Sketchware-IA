extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const CONFIG := {"amount": 24, "lifetime": 2.5, "speed": 4.0, "size": 0.18,
	"color": "#FF4530", "gravity_y": -2.0, "spread": 27.0, "loop": false}
var failures := 0

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var graph := Graph.new()
	var id := graph.add_object_at("particles_3d", Vector3(0, 1, 0))
	if id <= 0:
		_check(false, "insert Partículas 3D")
		quit(1)
		return
	_check(graph.update_object(id, {"emitter": CONFIG}), "configure")
	var invalid := CONFIG.duplicate()
	invalid.amount = 97
	_check(not graph.update_object(id, {"emitter": invalid}), "invalid particle count is rejected")
	invalid = CONFIG.duplicate()
	invalid.erase("loop")
	_check(not graph.update_object(id, {"emitter": invalid}), "missing field is rejected")
	var reopened := Graph.new()
	_check(reopened.from_json(graph.to_json()) and reopened.get_object(id).emitter == CONFIG, "save and reopen")
	var world := Node3D.new()
	root.add_child(world)
	var camera := Camera3D.new()
	world.add_child(camera)
	camera.position = Vector3(0, 1, 4)
	camera.make_current()
	var renderer := Renderer.new()
	renderer.set_editor_markers(true)
	renderer.rebuild(world, reopened.objects())
	var editor := renderer.get_node(id)
	_check(editor.get_node_or_null("ParticleMarker") != null and editor.get_node_or_null("Particles") == null, "idle editor shows only marker")
	_check(renderer.pick(camera, camera.unproject_position(editor.global_position)) == id, "marker selectable")
	renderer.set_editor_markers(false)
	renderer.rebuild(world, reopened.objects())
	var anchor := renderer.get_node(id)
	var emitter := anchor.get_node_or_null("Particles") as CPUParticles3D
	_check(emitter != null, "preview runs a real emitter")
	if emitter != null:
		_check(emitter.amount == 24 and is_equal_approx(emitter.lifetime, 2.5) and emitter.one_shot, "count, lifetime and loop")
		_check(is_equal_approx(emitter.initial_velocity_max, 4.0) and is_equal_approx(emitter.gravity.y, -2.0) and is_equal_approx(emitter.spread, 27.0), "speed, gravity and spread")
		_check(emitter.color.is_equal_approx(Color("#FF4530")) and emitter.mesh is SphereMesh
			and is_equal_approx(emitter.mesh.radius, 0.09), "color and particle size")
	_check(anchor.get_node_or_null("ParticleMarker") == null and anchor.find_children("*", "CollisionObject3D").is_empty(), "no preview marker or collider")
	for flags: Dictionary in [{"active": false, "visible": true}, {"active": true, "visible": false}]:
		_check(reopened.update_object(id, flags), "update active/visible")
		renderer.rebuild(world, reopened.objects())
		_check(renderer.get_node(id).get_node_or_null("Particles") == null, "disabled/hidden does not emit")
	if failures == 0:
		print("PASS: editable real CPUParticles3D properties, idle marker and no collisions.")
	quit(0 if failures == 0 else 1)

func _check(condition: bool, what: String) -> void:
	if not condition:
		printerr("FAIL: ", what)
		failures += 1
