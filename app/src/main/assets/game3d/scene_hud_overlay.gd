extends CanvasLayer
## Screen-space labels use a normalized, editor-authored viewport rectangle.

var _labels: Dictionary = {}
var _default_labels: Dictionary = {}
var _bars: Dictionary = {}
var _default_bars: Dictionary = {}

func populate(records: Array, images: Dictionary = {}) -> void:
	var canvas := Control.new()
	canvas.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(canvas)
	canvas.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	for record: Dictionary in records:
		if not record.active or not record.visible:
			continue
		if record.shape == "hud_image":
			var image := TextureRect.new()
			image.name = "HudImage%d" % record.id
			image.mouse_filter = Control.MOUSE_FILTER_IGNORE
			image.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
			image.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
			image.texture = images.get(record.hud_image.asset_id) as Texture2D
			_place_widget(canvas, image, record.hud_image)
			continue
		if record.shape == "hud_bar":
			_add_bar(canvas, record)
			continue
		if record.shape != "hud_text":
			continue
		var style: Dictionary = record.hud_text
		var label := Label.new()
		label.name = "HudText%d" % record.id
		label.text = style.text
		_labels[record.id] = label
		_default_labels[record.id] = style.text
		label.clip_text = true
		label.max_lines_visible = 1
		label.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
		label.mouse_filter = Control.MOUSE_FILTER_IGNORE
		label.add_theme_color_override("font_color", Color(style.color))
		label.add_theme_color_override("font_shadow_color", Color("#000000A8"))
		label.add_theme_constant_override("shadow_offset_x", 1)
		label.add_theme_constant_override("shadow_offset_y", 1)
		_place_widget(canvas, label, style)
		label.resized.connect(_fit_type.bind(label))
		_fit_type(label)

func _add_bar(canvas: Control, record: Dictionary) -> void:
	var style: Dictionary = record.hud_bar
	var bar := ProgressBar.new()
	bar.name = "HudBar%d" % record.id
	bar.mouse_filter = Control.MOUSE_FILTER_IGNORE
	bar.show_percentage = false
	bar.step = 0.0
	bar.value = style.value
	_bars[record.id] = bar
	_default_bars[record.id] = style.value
	var track := StyleBoxFlat.new()
	track.bg_color = Color("#151827DD")
	track.corner_radius_top_left = 5
	track.corner_radius_top_right = 5
	track.corner_radius_bottom_right = 5
	track.corner_radius_bottom_left = 5
	var fill := track.duplicate() as StyleBoxFlat
	fill.bg_color = Color(style.color)
	bar.add_theme_stylebox_override("background", track)
	bar.add_theme_stylebox_override("fill", fill)
	_place_widget(canvas, bar, style)

func _place_widget(canvas: Control, widget: Control, style: Dictionary) -> void:
	canvas.add_child(widget)
	widget.anchor_left = float(style.x) / 1000.0
	widget.anchor_top = float(style.y) / 1000.0
	widget.anchor_right = float(style.x + style.width) / 1000.0
	widget.anchor_bottom = float(style.y + style.height) / 1000.0
	widget.offset_left = 0
	widget.offset_top = 0
	widget.offset_right = 0
	widget.offset_bottom = 0

func apply_texts(changes: Dictionary) -> void:
	for id: int in changes:
		var label := _labels.get(id) as Label
		if is_instance_valid(label) and label.text != changes[id]:
			label.text = changes[id]

func apply_bars(changes: Dictionary) -> void:
	for id: int in changes:
		var bar := _bars.get(id) as ProgressBar
		if is_instance_valid(bar) and bar.value != changes[id]:
			bar.value = changes[id]

func reset_widgets() -> void:
	apply_texts(_default_labels)
	apply_bars(_default_bars)

func _fit_type(label: Label) -> void:
	var pixels := clampi(roundi(label.size.y * 0.48), 9, 72)
	if label.get_theme_font_size("font_size") != pixels:
		label.add_theme_font_size_override("font_size", pixels)

const MAX_IMAGE_BYTES := 4 * 1024 * 1024
const MAX_IMAGE_PIXELS := 2 * 1024 * 1024
const IMAGE_BUNDLE_PATH := "res://game3d-hud-images/"

static func read_bundled_image(id: String, format: String) -> PackedByteArray:
	# Callers provide only the validated SHA-256 and a fixed file type.
	if not _valid_image_ref(id, format):
		return PackedByteArray()
	var file := FileAccess.open(IMAGE_BUNDLE_PATH + id + "." + format, FileAccess.READ)
	if file == null or file.get_length() < 12 or file.get_length() > MAX_IMAGE_BYTES:
		return PackedByteArray()
	var size := file.get_length()
	var bytes := file.get_buffer(size)
	return bytes if bytes.size() == size else PackedByteArray()

static func _valid_image_ref(id: String, format: String) -> bool:
	if id.length() != 64 or format not in ["png", "jpg", "webp"]:
		return false
	for index in id.length():
		var code := id.unicode_at(index)
		if (code < 48 or code > 57) and (code < 97 or code > 102):
			return false
	return true

static func decode_image(data: PackedByteArray, id: String, format: String, pixel_budget: int) -> Image:
	if not _valid_image_ref(id, format) or data.size() < 12 or data.size() > MAX_IMAGE_BYTES:
		return null
	var hash := HashingContext.new()
	if hash.start(HashingContext.HASH_SHA256) != OK or hash.update(data) != OK or hash.finish().hex_encode() != id:
		return null
	var size := _encoded_image_size(data, format)
	if size.x < 1 or size.y < 1 or size.x > 2048 or size.y > 2048 or size.x * size.y > mini(MAX_IMAGE_PIXELS, pixel_budget):
		return null
	var result := Image.new()
	var error := ERR_FILE_UNRECOGNIZED
	match format:
		"png": error = result.load_png_from_buffer(data)
		"jpg": error = result.load_jpg_from_buffer(data)
		"webp": error = result.load_webp_from_buffer(data)
	return result if error == OK and result.get_size() == size else null

## Read the encoded dimensions before passing untrusted ZIP data to an image decoder.
## The native import does stricter container/CRC validation and decodes the entire image.
static func _encoded_image_size(bytes: PackedByteArray, format: String) -> Vector2i:
	if format == "png" and bytes.size() >= 33:
		if bytes.slice(0, 8).hex_encode() == "89504e470d0a1a0a" and _be32(bytes, 8) == 13 \
				and bytes.slice(12, 16).get_string_from_ascii() == "IHDR":
			return Vector2i(_be32(bytes, 16), _be32(bytes, 20))
	elif format == "jpg" and bytes[0] == 0xff and bytes[1] == 0xd8:
		var p := 2
		while p + 4 <= bytes.size() and bytes[p] == 0xff:
			p += 1
			while p < bytes.size() and bytes[p] == 0xff:
				p += 1
			if p + 3 > bytes.size():
				break
			var marker := bytes[p]
			p += 1
			var segment := (bytes[p] << 8) | bytes[p + 1]
			if segment < 2 or segment > bytes.size() - p:
				break
			if marker in [0xc0, 0xc1, 0xc2] and segment >= 11:
				return Vector2i((bytes[p + 5] << 8) | bytes[p + 6], (bytes[p + 3] << 8) | bytes[p + 4])
			if marker < 0xc0 or marker in [0xd8, 0xd9, 0xda]:
				break
			p += segment
	elif format == "webp" and bytes.slice(0, 4).get_string_from_ascii() == "RIFF" \
			and bytes.slice(8, 12).get_string_from_ascii() == "WEBP" and bytes.decode_u32(4) == bytes.size() - 8:
		var p := 12
		var canvas := Vector2i.ZERO
		var image := Vector2i.ZERO
		while p + 8 <= bytes.size():
			var kind := bytes.slice(p, p + 4).get_string_from_ascii()
			var len := bytes.decode_u32(p + 4)
			var start := p + 8
			if len > bytes.size() - start:
				return Vector2i.ZERO
			match kind:
				"VP8X":
					if p != 12 or len != 10 or (bytes[start] & 0xc3) != 0:
						return Vector2i.ZERO
					canvas = Vector2i(1 + _le24(bytes, start + 4), 1 + _le24(bytes, start + 7))
				"VP8L":
					if image != Vector2i.ZERO or len <= 5 or bytes[start] != 0x2f:
						return Vector2i.ZERO
					var packed := bytes.decode_u32(start + 1)
					image = Vector2i(1 + (packed & 0x3fff), 1 + ((packed >> 14) & 0x3fff))
				"VP8 ":
					if image != Vector2i.ZERO or len <= 10 or _le24(bytes, start + 3) != 0x2a019d:
						return Vector2i.ZERO
					image = Vector2i(bytes.decode_u16(start + 6) & 0x3fff, bytes.decode_u16(start + 8) & 0x3fff)
				"ANIM", "ANMF":
					return Vector2i.ZERO
			p = start + len + (len & 1)
		if p == bytes.size() and (canvas == Vector2i.ZERO or canvas == image):
			return image
	return Vector2i.ZERO

static func _be32(bytes: PackedByteArray, p: int) -> int:
	return (bytes[p] << 24) | (bytes[p + 1] << 16) | (bytes[p + 2] << 8) | bytes[p + 3]

static func _le24(bytes: PackedByteArray, p: int) -> int:
	return bytes[p] | (bytes[p + 1] << 8) | (bytes[p + 2] << 16)
