extends RefCounted
## Render vertices are also the source for editor picking and static collision.
## Nine authored samples are in row-major order, from negative Z to positive Z.

const SUBDIVISIONS := 12
const SURFACE_COLORS := {
	"grass": [Color("#285520"), Color("#73a839"), Color("#445226")],
	"earth": [Color("#583b24"), Color("#b7824a"), Color("#82633a")],
	"stone": [Color("#4b535c"), Color("#919b9d"), Color("#77766c")],
}

static func build(settings: Dictionary) -> ArrayMesh:
	var heights: Array = settings.heights
	var palette: Array = SURFACE_COLORS[settings.surface]
	var tool := SurfaceTool.new()
	tool.begin(Mesh.PRIMITIVE_TRIANGLES)
	var vertices := PackedVector3Array()
	var colors := PackedColorArray()
	var uvs := PackedVector2Array()
	for z in range(SUBDIVISIONS + 1):
		for x in range(SUBDIVISIONS + 1):
			var u := float(x) / SUBDIVISIONS
			var v := float(z) / SUBDIVISIONS
			var h := _height(heights, u, v)
			vertices.append(Vector3(u - 0.5, h, v - 0.5))
			colors.append(_color(palette, u, v, h))
			uvs.append(Vector2(u, v))

	var row := SUBDIVISIONS + 1
	for z in range(SUBDIVISIONS):
		for x in range(SUBDIVISIONS):
			var a := z * row + x
			var b := a + 1
			var c := a + row
			var d := c + 1
			for index: int in [a, b, c, b, d, c]:
				tool.set_color(colors[index])
				tool.set_uv(uvs[index])
				tool.add_vertex(vertices[index])
	tool.index()
	tool.generate_normals()
	var material := StandardMaterial3D.new()
	material.vertex_color_use_as_albedo = true
	material.roughness = 1.0
	tool.set_material(material)
	return tool.commit()

## Subdivides the authored surface without changing its relief: each of the
## four cells is two planar triangles on the same anti-diagonal as the mesh.
static func _height(values: Array, u: float, v: float) -> float:
	var x := mini(int(u * 2.0), 1)
	var z := mini(int(v * 2.0), 1)
	var fx := u * 2.0 - x
	var fz := v * 2.0 - z
	var i := z * 3 + x
	var a: float = values[i]
	var b: float = values[i + 1]
	var c: float = values[i + 3]
	var d: float = values[i + 4]
	if fx + fz <= 1.0:
		return a + (b - a) * fx + (c - a) * fz
	return d + (c - d) * (1.0 - fx) + (b - d) * (1.0 - fz)

## Deterministic vertex colors add broad grass patches and a finer grain
## without a texture, shaders, fake foliage or extra collision geometry.
static func _color(palette: Array, u: float, v: float, height: float) -> Color:
	var patch := 0.54 + sin(u * 13.0 + v * 2.0) * 0.14 + cos(v * 16.0 - u * 4.0) * 0.12
	var grain := sin(u * 43.0 + v * 27.0) * cos(v * 39.0 - u * 19.0)
	var shade := clampf(patch + grain * 0.07 + height * 0.025, 0.24, 0.90)
	var color: Color = palette[0].lerp(palette[1], shade)
	return color.lerp(palette[2], maxf(0.0, -grain - 0.45) * 0.27)
