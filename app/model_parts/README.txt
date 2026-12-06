Put the 4 model piece files here, next to this file:

  yolo26s_coco.onnx.part1
  yolo26s_coco.onnx.part2
  yolo11s_uvh26.onnx.part1
  yolo11s_uvh26.onnx.part2

The build joins them into the two original YOLO models and checks their SHA-256, so the models stay unchanged.
Each piece is about 19 MB, so the GitHub website can upload them (its limit is 25 MB per file).
