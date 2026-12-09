extends SceneTree

const BlockProgram := preload("res://game3d/scene_block_program.gd")

func _initialize() -> void:
	var from_cli := OS.get_cmdline_user_args()
	var path := "res://math_fixture.json" if from_cli.is_empty() else from_cli[0]
	var payload: Variant = JSON.parse_string(FileAccess.get_file_as_string(path))
	var object := Node3D.new()
	root.add_child(object)
	var program := BlockProgram.new()
	var success := true
	if not program.configure(payload, func(id: int) -> Node3D: return object if id == 1 else null):
		printerr("FAIL: rejected typed math program: ", program.last_error)
		quit(1)
		return
	success = success and program.run_event("start")
	success = success and is_equal_approx(program.get_variable("score"), 6.5)
	success = success and is_equal_approx(program.get_variable("signedRemainder"), -6.5)
	success = success and not program.run_event("update") and program.last_error == "Resto da divisão por zero."
	success = success and object.position == Vector3.ZERO and is_equal_approx(program.get_variable("score"), 6.5)
	success = success and not program.run_event("button_press") and program.last_error == "Divisão por zero."
	success = success and is_equal_approx(program.get_variable("score"), 6.5)
	var overflowing := {"start": [{"op":"set_var","args":["score",{"op":"multiply","args":[
		{"op":"maximum","args":[{"op":"number","args":[1]}, {"op":"number","args":[1000000]}]},
		{"op":"number","args":[1000000]}
	]}]}]}
	success = success and program.configure(overflowing, func(_id: int) -> Node3D: return null)
	success = success and not program.run_event("start") and program.last_error == "Resultado numérico fora dos limites."
	if success:
		print("PASS: all seven math blocks executed; signed fractional remainder, zero/overflow rollback")
	else:
		printerr("FAIL: math result, typed limit or rollback assertion: ", program.last_error)
	quit(0 if success else 1)
