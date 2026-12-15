class_name DataLoader

const DEFAULT_FOLDER := "res://../shared-data/"

static func load_json(path: String) -> Dictionary:
	var text := FileAccess.get_file_as_string(path)
	if text.is_empty():
		push_error("Cannot read file: %s (error code %d)" % [path, FileAccess.get_open_error()])
		return {}
	var data = JSON.parse_string(text)
	if data == null or typeof(data) != TYPE_DICTIONARY:
		push_error("Invalid JSON or wrong format: %s" % path)
		return {}
	return data

static func load_all(folder: String = DEFAULT_FOLDER) -> Dictionary:
	var scene := load_json(folder + "scene_state.json")
	var result := load_json(folder + "ray_result.json")
	if scene.is_empty() or result.is_empty():
		return {}
	for key in ["boxes", "ray"]:
		if not scene.has(key):
			push_error("scene_state.json is missing field: %s" % key)
			return {}
	for key in ["hit_id", "t", "tested_box_ids", "skipped_box_ids"]:
		if not result.has(key):
			push_error("ray_result.json is missing field: %s" % key)
			return {}
	return {"scene": scene, "result": result}

static func to_vec3(a: Array) -> Vector3:
	return Vector3(a[0], a[1], a[2])
