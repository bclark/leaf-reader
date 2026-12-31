#import "GuidedIPadORT.h"
#include <onnxruntime/onnxruntime_cxx_api.h>
#include <memory>

NSArray<NSData *> *LeafGuidedInfer(NSString *modelPath, NSData *pixels) {
    constexpr size_t count = 3 * 576 * 576;
    if (pixels.length != count * sizeof(float)) return nil;
    try {
        static Ort::Env env(ORT_LOGGING_LEVEL_WARNING, "Leaf Guided");
        static std::unique_ptr<Ort::Session> session;
        if (!session) {
            Ort::SessionOptions options;
            options.SetIntraOpNumThreads(2);
            options.SetInterOpNumThreads(1);
            options.AddConfigEntry("mlas.disable_kleidiai", "1");
            session = std::make_unique<Ort::Session>(env, modelPath.fileSystemRepresentation, options);
        }
        const int64_t shape[] = {1, 3, 576, 576};
        auto memory = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
        auto tensor = Ort::Value::CreateTensor<float>(
            memory, const_cast<float *>(static_cast<const float *>(pixels.bytes)), count, shape, 4);
        const char *input[] = {"input"};
        const char *outputs[] = {"dets", "labels"};
        auto result = session->Run(Ort::RunOptions{nullptr}, input, &tensor, 1, outputs, 2);
        auto a = result[0].GetTensorTypeAndShapeInfo(), b = result[1].GetTensorTypeAndShapeInfo();
        const auto boxes = a.GetShape(), logits = b.GetShape();
        if (boxes.size() != 3 || logits.size() != 3 || boxes[0] != 1 || logits[0] != 1 ||
            boxes[1] <= 0 || boxes[1] > 4096 || boxes[1] != logits[1] || boxes[2] != 4 || logits[2] < 2 || logits[2] > 128 ||
            a.GetElementType() != ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT ||
            b.GetElementType() != ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT) return nil;
        NSMutableData *scores = [NSMutableData dataWithLength:static_cast<size_t>(logits[1]) * sizeof(float)];
        const float *classes = result[1].GetTensorData<float>();
        auto *panelScores = static_cast<float *>(scores.mutableBytes);
        for (size_t row = 0; row < static_cast<size_t>(logits[1]); ++row) {
            panelScores[row] = classes[row * static_cast<size_t>(logits[2]) + 1];
        }
        return @[[NSData dataWithBytes:result[0].GetTensorData<float>() length:a.GetElementCount() * sizeof(float)], scores];
    } catch (const Ort::Exception &) {
        return nil;
    }
}
