class_name DataLoader

const SCENE_PATH := "res://../shared-data/scene_state.json"
const RESULT_PATH := "res://../shared-data/ray_result.json"

static func load_json(path: String) -> Dictionary:
	var text := FileAccess.get_file_as_string(path)
	if text.is_empty():
		push_error("Khong doc duoc file: %s (ma loi %d)" % [path, FileAccess.get_open_error()])
		return {}
	var data = JSON.parse_string(text)
	if data == null or typeof(data) != TYPE_DICTIONARY:
		push_error("JSON loi hoac sai dinh dang: %s" % path)
		return {}
	return data

static func load_all() -> Dictionary:
	var scene := load_json(SCENE_PATH)
	var result := load_json(RESULT_PATH)
	if scene.is_empty() or result.is_empty():
		return {}
	for key in ["boxes", "ray"]:
		if not scene.has(key):
			push_error("scene_state.json thieu truong: %s" % key)
			return {}
	for key in ["hit_id", "t", "tested_box_ids", "skipped_box_ids"]:
		if not result.has(key):
			push_error("ray_result.json thieu truong: %s" % key)
			return {}
	return {"scene": scene, "result": result}

static func to_vec3(a: Array) -> Vector3:
	return Vector3(a[0], a[1], a[2])
