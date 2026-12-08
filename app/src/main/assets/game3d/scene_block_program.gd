extends RefCounted
## Interpreter for validated 3D scene-block ASTs. The resolver is scoped to
## one scene instance and must return its live Node3D for each stable ID.
## Positions are local (like scene-graph transforms). Nothing executes arbitrary code.
## A successful configure() starts a new session; declared numeric vars start at zero.

const EVENTS := ["start", "update"]
const MAX_ID := 2147483647
const MAX_DEPTH := 16
const MAX_AST_NODES := 384
const MAX_REPEATS := 128
const MAX_INSTRUCTIONS := 1000
const MAX_NUMBER := 1000000.0
const MAX_POSITION := 1000.0
const EXPR_TYPES := {
	"number": "number", "get_x": "number", "get_y": "number", "get_z": "number",
	"get_var": "number", "add": "number", "boolean": "bool", "less_than": "bool",
}

var last_error := ""
var _initialized := false
var _program: Dictionary = {}
var _resolve: Callable
var _variables: Dictionary = {}

## Program contains arrays at start/update (omitted events are no-ops).
## Each command/reporter has op + ordered args. Control commands also have a
## body array; if alone may have an else array. Raw literals occur only in
## number/boolean, object-ID fields, and variable-name fields.
func configure(program: Dictionary, resolve: Callable) -> bool:
	last_error = ""
	if not resolve.is_valid():
		return _reject("Resolvedor da cena inválido.")
	var validation := _analyze(program)
	if validation.is_empty():
		return false
	var instances := {}
	for id: int in validation.ids:
		var node: Variant = resolve.call(id)
		if not node is Object or not is_instance_valid(node) or not node is Node3D:
			return _reject("Objeto 3D não encontrado: %d." % id)
		var instance: int = node.get_instance_id()
		if instances.has(instance):
			return _reject("IDs distintos apontam para o mesmo objeto 3D.")
		instances[instance] = true
	_program = _canonical_copy(program)
	_resolve = resolve
	_variables.clear()
	for name: String in validation.vars:
		_variables[name] = 0.0
	_initialized = true
	return true

## Checks detached scene data without constructing/rendering any Node3D.
## has_object(id) must return a boolean for each referenced stable ID.
func validate_schema(program: Variant, has_object: Callable) -> bool:
	last_error = ""
	if not has_object.is_valid():
		return _reject("Índice de objetos da cena inválido.")
	var validation := _analyze(program)
	if validation.is_empty():
		return false
	for id: int in validation.ids:
		if has_object.call(id) != true:
			return _reject("Objeto 3D não encontrado: %d." % id)
	return true

## Snapshot-safe canonical copy, or null for an invalid program. An empty
## Dictionary is a valid typed program, distinct from validation failure.
func canonical_schema(program: Variant, has_object: Callable) -> Variant:
	return _canonical_copy(program) if validate_schema(program, has_object) else null

func _canonical_copy(program: Dictionary) -> Dictionary:
	var result := program.duplicate(true)
	for event: String in result:
		for block: Dictionary in result[event]:
			_canonicalize_block(block)
	return result

func _canonicalize_block(block: Dictionary) -> void:
	if block.op in ["set_xyz", "move_xyz", "get_x", "get_y", "get_z"]:
		block.args[0] = int(block.args[0])
	elif block.op == "number":
		block.args[0] = float(block.args[0])
	for argument: Variant in block.args:
		if argument is Dictionary:
			_canonicalize_block(argument)
	for branch: String in ["body", "else"]:
		for child: Dictionary in block.get(branch, []):
			_canonicalize_block(child)

func _analyze(program: Variant) -> Dictionary:
	if not program is Dictionary:
		_reject("Programa de blocos inválido.")
		return {}
	for event: Variant in program:
		if not event is String or event not in EVENTS:
			_reject("Evento de blocos desconhecido.")
			return {}
	var validation := {"count": 0, "vars": {}, "reads": {}, "ids": {}}
	for event: String in EVENTS:
		if not _validate_body(program.get(event, []), 1, validation):
			return {}
	for name: String in validation.reads:
		if not validation.vars.has(name):
			_reject("Variável não declarada: %s." % name)
			return {}
	return validation

func get_variable(name: String) -> float:
	return _variables.get(name, 0.0)

## Executes an event transaction. Reads observe earlier staged statements.
## Any failure (including deletion or exhausted budget) discards all staged
## positions and variables from the event.
func run_event(event: String, instruction_budget: int = MAX_INSTRUCTIONS) -> bool:
	last_error = ""
	if not _initialized or not _resolve.is_valid() or event not in EVENTS:
		return _reject("Evento de blocos ou sessão inválidos.")
	if instruction_budget < 1 or instruction_budget > MAX_INSTRUCTIONS:
		return _reject("Limite de instruções inválido.")
	var tx := {
		"remaining": instruction_budget, "vars": _variables.duplicate(),
		"nodes": {}, "ids_by_instance": {}, "positions": {},
	}
	if not _execute(_program.get(event, []), tx):
		return false
	for id: int in tx.positions:
		if not is_instance_valid(tx.nodes[id]):
			return _reject("Objeto removido durante a execução: %d." % id)
	for id: int in tx.positions:
		var object: Node3D = tx.nodes[id]
		object.position = tx.positions[id]
	_variables = tx.vars
	return true

func _reject(message: String) -> bool:
	last_error = message
	return false

func _count(depth: int, state: Dictionary) -> bool:
	state.count += 1
	if depth > MAX_DEPTH or state.count > MAX_AST_NODES:
		return _reject("Programa de blocos excede o limite de tamanho ou de encaixes.")
	return true

func _validate_body(body: Variant, depth: int, state: Dictionary) -> bool:
	if not body is Array or body.size() > MAX_AST_NODES:
		return _reject("Sequência de blocos inválida.")
	for node: Variant in body:
		if not _validate_statement(node, depth, state):
			return false
	return true

func _header_valid(node: Variant) -> bool:
	return node is Dictionary and node.get("op") is String and node.get("args") is Array

func _validate_statement(node: Variant, depth: int, state: Dictionary) -> bool:
	if not _count(depth, state):
		return false
	if not _header_valid(node):
		return _reject("Comando de bloco inválido.")
	var op: String = node.op
	var args: Array = node.args
	match op:
		"set_xyz", "move_xyz":
			if node.size() != 2 or args.size() != 4 or not _validate_id(args[0], state):
				return _reject("Alvo ou argumentos inválidos para %s." % op)
			for i: int in range(1, 4):
				if not _validate_expression(args[i], "number", depth + 1, state):
					return false
			return true
		"set_var":
			if node.size() != 2 or args.size() != 2 or not _valid_name(args[0]):
				return _reject("Nome ou argumentos de variável inválidos.")
			state.vars[args[0]] = true
			return _validate_expression(args[1], "number", depth + 1, state)
		"if", "repeat":
			var has_else: bool = op == "if" and node.has("else")
			if node.size() != (4 if has_else else 3) or args.size() != 1 or not node.has("body"):
				return _reject("Estrutura inválida para %s." % op)
			if not _validate_expression(args[0], "bool" if op == "if" else "number", depth + 1, state):
				return false
			if op == "repeat" and args[0].op == "number" and not _valid_repeat(args[0].args[0]):
				return _reject("Repita requer inteiro entre 0 e %d." % MAX_REPEATS)
			if not _validate_body(node.body, depth + 1, state):
				return false
			return not has_else or _validate_body(node["else"], depth + 1, state)
	return _reject("Comando de bloco desconhecido: %s." % op)

func _validate_expression(node: Variant, expected: String, depth: int, state: Dictionary) -> bool:
	if not _count(depth, state):
		return false
	if not _header_valid(node) or node.size() != 2 or EXPR_TYPES.get(node.op) != expected:
		return _reject("Entrada de bloco exige um valor do tipo %s." % expected)
	var args: Array = node.args
	match node.op:
		"number":
			return (args.size() == 1 and _valid_number(args[0])) or _reject("Constante numérica inválida.")
		"boolean":
			return (args.size() == 1 and args[0] is bool) or _reject("Constante booleana inválida.")
		"get_x", "get_y", "get_z":
			return (args.size() == 1 and _validate_id(args[0], state)) or _reject("Referência de objeto inválida.")
		"get_var":
			if args.size() != 1 or not _valid_name(args[0]):
				return _reject("Referência de variável inválida.")
			state.reads[args[0]] = true
			return true
		"add", "less_than":
			if args.size() != 2:
				return _reject("Operação binária exige duas entradas.")
			return _validate_expression(args[0], "number", depth + 1, state) and _validate_expression(args[1], "number", depth + 1, state)
	return _reject("Expressão de bloco desconhecida.")

func _validate_id(value: Variant, state: Dictionary) -> bool:
	if not (value is int or value is float) or not is_finite(float(value)) or value < 1 or value > MAX_ID or float(value) != floorf(float(value)):
		return false
	state.ids[int(value)] = true
	return true

func _valid_number(value: Variant) -> bool:
	return (value is int or value is float) and is_finite(float(value)) and absf(float(value)) <= MAX_NUMBER

func _valid_repeat(value: float) -> bool:
	return value >= 0 and value <= MAX_REPEATS and floorf(value) == value

func _valid_name(value: Variant) -> bool:
	if not value is String or value.length() == 0 or value.length() > 32:
		return false
	for i: int in range(value.length()):
		var code: int = value.unicode_at(i)
		if code == 95 or (code >= 65 and code <= 90) or (code >= 97 and code <= 122):
			continue
		if i == 0 or code < 48 or code > 57:
			return false
	return true

func _consume(tx: Dictionary) -> bool:
	if tx.remaining <= 0:
		return _reject("Limite de instruções do evento excedido.")
	tx.remaining -= 1
	return true

func _execute(commands: Array, tx: Dictionary) -> bool:
	for command: Dictionary in commands:
		if not _consume(tx):
			return false
		var args: Array = command.args
		match command.op:
			"set_xyz", "move_xyz":
				var xyz: Array[float] = []
				for i: int in range(1, 4):
					var value: Variant = _evaluate(args[i], tx)
					if value == null:
						return false
					xyz.append(value)
				var id := int(args[0])
				var previous: Variant = _position(id, tx)
				if previous == null:
					return false
				var position := Vector3(xyz[0], xyz[1], xyz[2])
				if command.op == "move_xyz":
					position += previous
				if not _valid_position(position):
					return _reject("Posição fora dos limites da cena.")
				tx.positions[id] = position
			"set_var":
				var value: Variant = _evaluate(args[1], tx)
				if value == null:
					return false
				tx.vars[args[0]] = value
			"if":
				var condition: Variant = _evaluate(args[0], tx)
				if condition == null or not _execute(command.body if condition else command.get("else", []), tx):
					return false
			"repeat":
				var repeats: Variant = _evaluate(args[0], tx)
				if repeats == null:
					return false
				if not _valid_repeat(repeats):
					return _reject("Repita requer inteiro entre 0 e %d." % MAX_REPEATS)
				for i: int in range(int(repeats)):
					if not _consume(tx) or not _execute(command.body, tx):
						return false
	return true

func _evaluate(node: Dictionary, tx: Dictionary) -> Variant:
	if not _consume(tx):
		return null
	var args: Array = node.args
	match node.op:
		"number":
			return float(args[0])
		"boolean":
			return args[0]
		"get_var":
			return tx.vars[args[0]]
		"get_x", "get_y", "get_z":
			var pos: Variant = _position(int(args[0]), tx)
			if pos == null:
				return null
			var axis: int = {"get_x": 0, "get_y": 1, "get_z": 2}[node.op]
			return pos[axis]
		"add", "less_than":
			var left: Variant = _evaluate(args[0], tx)
			if left == null:
				return null
			var right: Variant = _evaluate(args[1], tx)
			if right == null:
				return null
			if node.op == "less_than":
				return left < right
			var result: float = left + right
			if _valid_number(result):
				return result
			_reject("Resultado numérico fora dos limites.")
	return null

func _position(id: int, tx: Dictionary) -> Variant:
	if not tx.nodes.has(id):
		var node: Variant = _resolve.call(id)
		if not node is Object or not is_instance_valid(node) or not node is Node3D:
			_reject("Objeto 3D não encontrado: %d." % id)
			return null
		var instance: int = node.get_instance_id()
		if tx.ids_by_instance.has(instance):
			_reject("IDs distintos apontam para o mesmo objeto 3D.")
			return null
		tx.ids_by_instance[instance] = id
		tx.nodes[id] = node
	var live: Variant = tx.nodes[id]
	if not is_instance_valid(live):
		_reject("Objeto removido durante a execução: %d." % id)
		return null
	var position: Vector3 = tx.positions.get(id, live.position)
	if not _valid_position(position):
		_reject("Posição do objeto fora dos limites da cena.")
		return null
	return position

func _valid_position(position: Vector3) -> bool:
	return position.is_finite() and absf(position.x) <= MAX_POSITION and absf(position.y) <= MAX_POSITION and absf(position.z) <= MAX_POSITION
