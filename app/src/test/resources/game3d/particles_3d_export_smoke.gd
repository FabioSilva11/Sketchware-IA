extends SceneTree
## Run against the original Java-produced collection ZIP.
func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var scene: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := scene.instantiate()
	root.add_child(host)
	await physics_frame
	await physics_frame
	var runtime: Node = host.get_node("SceneRunner").runtime
	if not is_instance_valid(runtime):
		return _fail("ZIP initial scene unavailable")
	var anchor: Node3D = runtime.renderer.get_node(1)
	var emitter := anchor.get_node_or_null("Particles") as CPUParticles3D if anchor != null else null
	if emitter == null or not emitter.emitting or not emitter.one_shot or emitter.amount != 24 \
		or not emitter.color.is_equal_approx(Color("#FF4530")) or not is_equal_approx(emitter.lifetime, 2.5):
		return _fail("authored engine emitter did not begin")
	if anchor.get_node_or_null("ParticleMarker") != null or not anchor.find_children("*", "CollisionObject3D").is_empty():
		return _fail("editor marker or unwanted collisions leaked")
	emitter.emitting = false
	runtime.actor.restart()
	if not emitter.emitting:
		return _fail("preview restart did not restart one-shot emission")
	print("PASS: actual Java ZIP runs the authored one-shot emitter and restarts emission.")
	quit(0)

func _fail(message: String) -> void:
	printerr("FAIL: ", message)
	quit(1)
