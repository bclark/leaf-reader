#import <Foundation/Foundation.h>
NS_ASSUME_NONNULL_BEGIN
/// Receives the pinned 1×3×576×576 float input and returns owned box and class-1 logit bytes.
FOUNDATION_EXPORT NSArray<NSData *> * _Nullable LeafGuidedInfer(NSString *modelPath, NSData *pixels);
NS_ASSUME_NONNULL_END
