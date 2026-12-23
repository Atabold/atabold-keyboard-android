#ifdef NDEBUG
#error Build the extension capacity test with assertions enabled.
#endif

#include <cassert>
#include <cstdint>
#include <string>
#include <vector>

#include "sentencepiece_model.pb.h"

namespace {
namespace pb = google::protobuf::internal;
using Message = sentencepiece::NormalizerSpec;
using Extension = pb::ExtensionIdentifier<Message, pb::PrimitiveTypeTraits<int32_t>,
                                          pb::WireFormatLite::TYPE_INT32, false>;

constexpr int kFlatLimit = pb::ExtensionSet::kMaximumFlatCapacity;

void CheckValues(const Message& message, const std::vector<Extension>& fields, int count) {
  assert(message._extensions_.is_large() == (count > kFlatLimit));
  for (int i = 0; i < count; ++i) {
    assert(message.HasExtension(fields[i]));
    assert(message.GetExtension(fields[i]) == i + 1);
  }
  assert(!message.HasExtension(fields[count]));
}

void CheckRoundTrip(const Message& message, const std::vector<Extension>& fields, int count) {
  CheckValues(message, fields, count);
  std::string bytes;
  assert(message.SerializeToString(&bytes));
  Message parsed;
  assert(parsed.ParseFromString(bytes));
  CheckValues(parsed, fields, count);
}
}  // namespace

int main() {
  std::vector<Extension> fields;
  // NormalizerSpec reserves field numbers from 200 onward for extensions.
  for (int i = 0; i < kFlatLimit + 2; ++i) fields.emplace_back(200 + i, 0);

  for (int count : {kFlatLimit - 1, kFlatLimit, kFlatLimit + 1}) {
    Message inserted;
    Message even;
    Message odd;
    for (int i = count - 1; i >= 0; --i) {
      inserted.SetExtension(fields[i], i + 1);
      (i % 2 == 0 ? even : odd).SetExtension(fields[i], i + 1);
    }
    CheckRoundTrip(inserted, fields, count);
    even.MergeFrom(odd);
    CheckRoundTrip(even, fields, count);

    // A flat destination can also be merged with an already-large source.
    Message merged;
    merged.SetExtension(fields[0], 0);
    merged.MergeFrom(inserted);
    CheckRoundTrip(merged, fields, count);
  }
}
