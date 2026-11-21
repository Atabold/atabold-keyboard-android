GGML := ../../native/jni/src/ggml
SOURCES := $(addprefix $(GGML)/,ggml.c ggml-alloc.c ggml-backend.c ggml-quants.c)
BUILD_DIR ?= ../../build/native-tests
ALLOCATOR_TEST := $(BUILD_DIR)/ggml-allocator-test

.PHONY: check
check: $(ALLOCATOR_TEST)
	$(ALLOCATOR_TEST)

$(ALLOCATOR_TEST): ggml_allocator_test.c $(SOURCES) $(wildcard $(GGML)/ggml*.h)
	mkdir -p $(BUILD_DIR)
	$(CC) $(CPPFLAGS) $(CFLAGS) -std=gnu11 -O1 -g -fno-omit-frame-pointer -fsanitize=address \
		-I$(GGML) ggml_allocator_test.c $(SOURCES) $(LDFLAGS) -pthread -lm -o $@
