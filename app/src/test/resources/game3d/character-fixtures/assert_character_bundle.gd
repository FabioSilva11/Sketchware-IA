extends SceneTree
## Smoke the real Java-produced ZIP extracted with its bundled main scene.
func _initialize() -> void:
	call_deferred("_run")

func _expect(condition: bool, detail: String) -> bool:
	if not condition:
		push_error(detail)
		quit(1)
	return condition

func _run() -> void:
	var entry := load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene
	if not _expect(entry != null, "Bundle has no main scene"):
		return
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node_or_null("SceneRunner")
	if not _expect(runner != null and runner.runtime != null, "Bundle scene failed to start"):
		return
	var actor := runner.runtime.actor.get_node_or_null("Player") as CharacterBody3D
	var visual := actor.get_node_or_null("CharacterVisual") as Node3D if actor != null else null
	if not _expect(visual != null and not actor.get_node("Mesh").visible and actor.get_node("Collision").shape is ConvexPolygonShape3D,
			"Bundle lost the animated visual or original collider"):
		return
	var player := visual.find_children("*", "AnimationPlayer", true, false)[0] as AnimationPlayer
	var rig := visual.find_children("*", "Skeleton3D", true, false)[0] as Skeleton3D
	if not _expect(not player.is_playing(), "Aparência sozinha iniciou animação"):
		return
	if not _expect(runner.runtime._run_scene_event("button_press") and player.current_animation == "Andar",
			"Botão com bloco explícito não escolheu animação"):
		return
	var Collection := load("res://game3d/scene_collection.gd") as GDScript
	var Playtest := load("res://game3d/scene_playtest.gd") as GDScript
	var collection = Collection.new()
	if not _expect(collection.open("res://scene-collection-v1.json"), "Can't verify canonical actor in bundle"):
		return
	var scene: Dictionary = collection.read_scene(collection.initial_id())
	var actor_id := 0
	for record: Dictionary in scene.objects:
		if record.shape == "character":
			actor_id = record.id
			record.erase("character_visual")
	if not _expect(actor_id > 0 and runner.runtime._runtime_object(actor_id) == actor, "Bundle changed actor identity"):
		return
	scene.erase("program")
	var plain = Playtest.new()
	if not _expect(plain.configure(scene), "Can't compare original hull"):
		return
	root.add_child(plain)
	var original := (plain.actor.player.get_node("Collision") as CollisionShape3D).shape as ConvexPolygonShape3D
	var animated := (actor.get_node("Collision") as CollisionShape3D).shape as ConvexPolygonShape3D
	if not _expect(original.points == animated.points, "Animated actor has a different hull from the same unskinned actor"):
		return
	plain.free()

	var arm := rig.find_bone("Braco")
	await create_timer(0.05).timeout
	var early := rig.get_bone_pose_rotation(arm)
	await create_timer(0.40).timeout
	if not _expect(early.angle_to(rig.get_bone_pose_rotation(arm)) > 0.7, "Bundled clip did not animate the skinned bone"):
		return
	if not _expect(runner.restart_current() and runner.runtime.actor.player.get_node_or_null("CharacterVisual") != null,
			"Bundled restart lost animated visual"):
		return
	var new_visual: Node = runner.runtime.actor.player.get_node("CharacterVisual")
	var restarted_player := new_visual.find_children("*", "AnimationPlayer", true, false)[0] as AnimationPlayer
	if not _expect(not restarted_player.is_playing(), "Reiniciar tocou clipe reservado ao botão"):
		return
	host.free()
	await process_frame
	print("PASS: Java ZIP main used explicit clip, effective skin pose, same actor ID/hull, and restart")
	quit(0)
