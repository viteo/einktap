APP_NAME     := einktap
PKG_NAME     := com.example.einktap
MIN_SDK      := 29
TARGET_SDK   := 35

# Pinned standalone tool versions (see tools/LatestVersions.java or Google Maven / repository2-3.xml)
# Maven index: https://dl.google.com/dl/android/maven2/com/android/tools/{build/aapt2,r8,build/apksig}/maven-metadata.xml
# SDK index:   https://dl.google.com/android/repository/repository2-3.xml
AAPT2_VER    := 9.5.3-16666295
R8_VER       := 9.5.34
APKSIG_VER   := 9.5.3
PLATFORM_ZIP := platform-35_r02.zip

TOOLS_DIR    := .tools
BUILD_DIR    := build
SRC_DIR      := src
OUT_APK      := $(BUILD_DIR)/$(APP_NAME).apk

# Signing keystore generated once via keytool (kept outside build/ so `make clean` preserves it)
KEYSTORE     := debug.keystore
# Key alias inside KEYSTORE used for signing
KEY_ALIAS    := debug
# Store and key password (debug default)
KEY_PASS     := android

ifeq ($(OS),Windows_NT)
  EXE        := .exe
  AAPT2_OS   := windows
else
  EXE        :=
  AAPT2_OS   := linux
endif

AAPT2        := $(TOOLS_DIR)/aapt2$(EXE)
R8_JAR       := $(TOOLS_DIR)/r8.jar
APKSIG_JAR   := $(TOOLS_DIR)/apksig.jar
ANDROID_JAR  := $(TOOLS_DIR)/android.jar

MAVEN_BASE   := https://dl.google.com/dl/android/maven2
REPO_BASE    := https://dl.google.com/android/repository

# Version comes from git: the short commit hash names the build, and the
# commit count keeps versionCode increasing on every commit.
VERSION_NAME := $(shell git rev-parse --short HEAD 2>/dev/null)
VERSION_CODE := $(shell git rev-list --count HEAD 2>/dev/null)
VERSION_NAME := $(if $(VERSION_NAME),$(VERSION_NAME),0.0.0)
VERSION_CODE := $(if $(VERSION_CODE),$(VERSION_CODE),1)

JAVA_SRCS    := $(wildcard $(SRC_DIR)/*.java $(SRC_DIR)/*/*.java $(SRC_DIR)/*/*/*.java)

.PHONY: all fetch install run clean distclean FORCE

all: $(OUT_APK)

FORCE:

fetch: $(AAPT2) $(R8_JAR) $(APKSIG_JAR) $(ANDROID_JAR)

$(TOOLS_DIR):
	mkdir -p $(TOOLS_DIR)

$(R8_JAR): | $(TOOLS_DIR)
	curl -fL "$(MAVEN_BASE)/com/android/tools/r8/$(R8_VER)/r8-$(R8_VER).jar" -o $@

$(APKSIG_JAR): | $(TOOLS_DIR)
	curl -fL "$(MAVEN_BASE)/com/android/tools/build/apksig/$(APKSIG_VER)/apksig-$(APKSIG_VER).jar" -o $@

$(AAPT2): | $(TOOLS_DIR)
	curl -fL "$(MAVEN_BASE)/com/android/tools/build/aapt2/$(AAPT2_VER)/aapt2-$(AAPT2_VER)-$(AAPT2_OS).jar" -o $(TOOLS_DIR)/aapt2.jar
	cd $(TOOLS_DIR) && jar xf aapt2.jar aapt2$(EXE) && rm -f aapt2.jar
ifneq ($(OS),Windows_NT)
	chmod +x $(AAPT2)
endif

$(ANDROID_JAR): | $(TOOLS_DIR)
	curl -fL "$(REPO_BASE)/$(PLATFORM_ZIP)" -o $(TOOLS_DIR)/platform.zip
	cd $(TOOLS_DIR) && jar xf platform.zip android-$(TARGET_SDK)/android.jar && mv android-$(TARGET_SDK)/android.jar android.jar && rmdir android-$(TARGET_SDK) && rm -f platform.zip

$(KEYSTORE):
	keytool -genkeypair -keystore $(KEYSTORE) -storetype PKCS12 \
		-alias $(KEY_ALIAS) -keyalg RSA -keysize 2048 -validity 10000 \
		-storepass $(KEY_PASS) -keypass $(KEY_PASS) \
		-dname "CN=Debug,O=MiniEpaper,C=US"

# Rewritten only when the version changes, so a plain `make` stays incremental
# while a new commit or tag rebuilds the APK with the new version.
$(BUILD_DIR)/version: FORCE
	@mkdir -p $(BUILD_DIR)
	@echo '$(VERSION_CODE) $(VERSION_NAME)' | cmp -s - $@ \
		|| echo '$(VERSION_CODE) $(VERSION_NAME)' > $@

$(BUILD_DIR)/base.apk: AndroidManifest.xml $(AAPT2) $(ANDROID_JAR) $(BUILD_DIR)/version
	mkdir -p $(BUILD_DIR)
	$(AAPT2) link -o $@ -I $(ANDROID_JAR) --manifest AndroidManifest.xml \
		--min-sdk-version $(MIN_SDK) --target-sdk-version $(TARGET_SDK) \
		--version-code $(VERSION_CODE) --version-name $(VERSION_NAME)

$(BUILD_DIR)/classes.dex: $(JAVA_SRCS) $(R8_JAR) $(ANDROID_JAR)
	rm -rf $(BUILD_DIR)/classes
	mkdir -p $(BUILD_DIR)/classes
	javac --release 17 -cp "$(ANDROID_JAR)" -d $(BUILD_DIR)/classes $(JAVA_SRCS)
	jar cf $(BUILD_DIR)/classes.jar -C $(BUILD_DIR)/classes .
	java -cp $(R8_JAR) com.android.tools.r8.D8 \
		--min-api $(MIN_SDK) --lib $(ANDROID_JAR) --output $(BUILD_DIR) \
		$(BUILD_DIR)/classes.jar

$(BUILD_DIR)/unsigned.apk: $(BUILD_DIR)/base.apk $(BUILD_DIR)/classes.dex
	cp $(BUILD_DIR)/base.apk $@
	jar ufM $@ -C $(BUILD_DIR) classes.dex

$(OUT_APK): $(BUILD_DIR)/unsigned.apk tools/SignApk.java $(APKSIG_JAR) $(KEYSTORE)
	java -cp "$(APKSIG_JAR)" tools/SignApk.java \
		$(MIN_SDK) $(BUILD_DIR)/unsigned.apk $@ \
		$(KEYSTORE) $(KEY_PASS) $(KEY_ALIAS) $(KEY_PASS)

install: $(OUT_APK)
	adb install -r $(OUT_APK)

run: install
	adb shell am start -n $(PKG_NAME)/.MainActivity

clean:
	rm -rf $(BUILD_DIR)

distclean: clean
	rm -rf $(TOOLS_DIR) $(KEYSTORE)
