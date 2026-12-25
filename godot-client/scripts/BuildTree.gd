# Tree diagram that grows one node per build step. Click a built node to jump to it.
extends Control

signal node_clicked(index: int)

const NODE := Vector2(62, 46)
const GAP_X := 68.0
const GAP_Y := 64.0
const LEFT_HALF := Color("ff7ad9")
const RIGHT_HALF := Color("ffb020")
const LEAF := Color("2dffa0")
const FILL := Color("223061")
const FAINT := Color("5a6b8c")
const AXIS_TEXT := Color("ffe066")

var steps: Array = []
var current := -1
var centers := {} # node id -> centre of its rectangle
var index_of := {} # node id -> step index
var next_leaf := 0

func set_tree(new_steps: Array):
	steps = new_steps
	current = -1
	centers = {}
	index_of = {}
	next_leaf = 0
	for i in steps.size():
		index_of[steps[i]["id"]] = i
	if steps.is_empty():
		return
	_place("root", 0)
	var depth := 0
	for id in centers:
		depth = maxi(depth, id.length() - 4)
	custom_minimum_size = Vector2(next_leaf * GAP_X, depth * GAP_Y + NODE.y + 8)
	queue_redraw()

# Leaves take the next free column; a parent sits between its two children
func _place(id: String, depth: int) -> float:
	var x: float
	if int(steps[index_of[id]]["axis"]) < 0:
		x = (next_leaf + 0.5) * GAP_X
		next_leaf += 1
	else:
		x = (_place(id + "L", depth + 1) + _place(id + "R", depth + 1)) * 0.5
	centers[id] = Vector2(x, depth * GAP_Y + NODE.y * 0.5 + 4)
	return x

func show_step(i: int):
	current = i
	queue_redraw()

# Where the current node is, so the caller can scroll to it
func current_position() -> Vector2:
	return _shift() + centers[steps[current]["id"]]

func _shift() -> Vector2: # centre a narrow tree inside the panel
	return Vector2(maxf(0.0, (size.x - custom_minimum_size.x) * 0.5), 0)

func _gui_input(event):
	if event is InputEventMouseButton and event.pressed and event.button_index == MOUSE_BUTTON_LEFT:
		for id in centers:
			if index_of[id] <= current and Rect2(centers[id] + _shift() - NODE * 0.5, NODE).has_point(event.position):
				node_clicked.emit(index_of[id])
				return

func _text(pos: Vector2, text: String, font_size: int, color: Color):
	draw_string(get_theme_default_font(), pos + Vector2(-NODE.x * 0.5, 0), text, HORIZONTAL_ALIGNMENT_CENTER, NODE.x, font_size, color)

func _draw():
	if current < 0:
		return
	var shift := _shift()
	for id in centers:
		var i: int = index_of[id]
		var built := i <= current
		var parent: String = "" if id == "root" else id.substr(0, id.length() - 1)
		# a child appears, dimmed, as soon as its parent has been split
		if not built and (parent == "" or index_of[parent] > current):
			continue
		var s: Dictionary = steps[i]
		var c: Vector2 = centers[id] + shift
		var leaf := int(s["axis"]) < 0
		var side := Color("8fa8ff")
		if parent != "":
			side = LEFT_HALF if id.ends_with("L") else RIGHT_HALF
			draw_line(centers[parent] + shift + Vector2(0, NODE.y * 0.5), c - Vector2(0, NODE.y * 0.5), side if built else FAINT, 2.0, true)
		var rect := Rect2(c - NODE * 0.5, NODE)
		var border := FAINT
		if built:
			border = LEAF if leaf else side
		draw_rect(rect, FILL if built else Color(FILL, 0.35))
		draw_rect(rect, border, false, 2.0)
		if i == current:
			draw_rect(rect.grow(4), Color.WHITE, false, 3.0)
		var short: String = id if id == "root" else id.substr(4)
		_text(c + Vector2(0, -9), "%s n=%d" % [short, s["boxes"].size()], 12, Color.WHITE if built else FAINT)
		if not built:
			_text(c + Vector2(0, 11), "waiting", 11, FAINT)
		elif leaf:
			var ids: Array = s["boxes"].map(func(b): return b.replace("box_", ""))
			_text(c + Vector2(0, 6), " ".join(ids.slice(0, 2)), 10, LEAF)
			_text(c + Vector2(0, 18), " ".join(ids.slice(2)), 10, LEAF)
		else:
			_text(c + Vector2(0, 11), "split %s" % ["x", "y", "z"][int(s["axis"])], 12, AXIS_TEXT)
