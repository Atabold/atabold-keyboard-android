protobuf := ../../src/third_party/protobuf-lite
messages := ../../src/sentencepiece/builtin_pb
build := build
sources := $(wildcard $(protobuf)/*.cc) $(messages)/sentencepiece_model.pb.cc extension_capacity_test.cc
objects := $(addprefix $(build)/,$(notdir $(sources:.cc=.o)))
vpath %.cc $(protobuf) $(messages)

compile_flags := -std=c++17 -pthread -DHAVE_PTHREAD -I$(protobuf) -I$(messages)

.PHONY: check
check: $(build)/extension_capacity_test
	$<

$(build)/extension_capacity_test: $(objects)
	$(CXX) $(CXXFLAGS) $(LDFLAGS) -pthread $^ -o $@

# Only the test reads the runtime's private representation and threshold.
$(build)/extension_capacity_test.o: compile_flags += -fno-access-control

$(build)/%.o: %.cc | $(build)
	$(CXX) $(CPPFLAGS) $(CXXFLAGS) $(compile_flags) -MMD -MP -c $< -o $@

$(build):
	mkdir -p $@

-include $(objects:.o=.d)
