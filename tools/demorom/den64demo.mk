BUILD_DIR=build
LIBDRAGON_PREVIEW = 2
include $(N64_INST)/include/n64.mk

all: hollowhop.z64 nighthop.z64 dunedash.z64 candyhack.z64

$(BUILD_DIR)/hollowhop.elf: $(BUILD_DIR)/main.o
$(BUILD_DIR)/nighthop.elf: $(BUILD_DIR)/night.o
$(BUILD_DIR)/dunedash.elf: $(BUILD_DIR)/dune.o
$(BUILD_DIR)/candyhack.elf: $(BUILD_DIR)/candy.o
hollowhop.z64: N64_ROM_TITLE="Hollow Hop"
nighthop.z64: N64_ROM_TITLE="Pip's Night Hop"
dunedash.z64: N64_ROM_TITLE="Dune Dash"
# the "ROM hack" target: same title as Hollow Hop, shipped only as a .bps patch
candyhack.z64: N64_ROM_TITLE="Hollow Hop"

clean:
	rm -rf $(BUILD_DIR) *.z64
-include $(wildcard $(BUILD_DIR)/*.d)
.PHONY: all clean
