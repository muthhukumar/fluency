# JDK 25: prefer Android Studio's bundled JBR 25 when present; otherwise use the shell's JAVA_HOME.
JBR := /Applications/Android Studio.app/Contents/jbr/Contents/Home
JAVA_HOME := $(shell if [ -x "$(JBR)/bin/java" ]; then echo "$(JBR)"; else printf '%s' "$${JAVA_HOME}"; fi)
export JAVA_HOME

# Locally use the kit wrapper when it is installed; public users fall back to ./gradlew.
GW := $(shell command -v kit >/dev/null 2>&1 && echo "kit gw" || echo "./gradlew")

.PHONY: check emu install apk release publish releases test

check:            ## Verify the toolchain (JDK, SDK, Gradle)
	@echo "JAVA_HOME=$(JAVA_HOME)"
	@"$(JAVA_HOME)/bin/java" -version 2>&1 | head -2
	@$(GW) --version | sed -n '1,12p'
	@echo "SDK: $$ANDROID_HOME $$ANDROID_SDK_ROOT"

emu:              ## Boot the shared emulator if it isn't running
	kit android-emu

install:          ## Debug build installed on the emulator (no version bump)
	$(GW) :app:installDebug -PnoBump

apk:              ## Debug APK
	$(GW) :app:assembleDebug -PnoBump

release:          ## Signed release APK (bumps version.properties)
	$(GW) :app:assembleRelease

test:             ## Unit tests
	$(GW) test -PnoBump

publish:          ## Publishing is a push to main: CI builds, signs and makes a GitHub Release
	@echo "Publish by pushing to main: .github/workflows/release-apk.yml builds, signs and releases it."
	@echo "First time: add the workflow's 4 RELEASE_* secrets in GitHub Actions. Check with: make releases"
	@exit 1

releases:         ## Latest release runs and the newest GitHub Release
	gh run list --workflow release-apk.yml --limit 3
	gh release view --json tagName,publishedAt,assets -q '{tag: .tagName, at: .publishedAt, assets: [.assets[].name]}'
