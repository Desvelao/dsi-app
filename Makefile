# Shortcuts for building and checking the app.
# Locally every command runs inside Docker. On CI (no Docker wrapper) use: make <target> RUN=
# App parameters (APP_NAME, APP_ID, APP_URL, APP_VERSION_NAME, APP_VERSION_CODE) are read from the
# environment, so:  APP_URL=https://example.com make debug

RUN    ?= docker compose run --rm dev
GRADLE  = $(RUN) ./gradlew

# Debug APKs are copied to $(DIST)/<app-name>-<version>-<YYYYMMDDHHmm>.apk (name from APP_NAME_<EDITION>, then app.properties).
ifndef STAMP
STAMP := $(shell date +%Y%m%d%H%M)
endif
DIST        ?= dist
# Dev builds: versionName is <version>-<stamp> (stamp: YYYYMMDDHHmm). The version is APP_VERSION_NAME (environment,
# then app.properties, then the latest CHANGELOG.md release).
# versionCode is the yyMMddHH part of the stamp, because the full stamp does not fit Android's 32-bit versionCode. Release builds are not affected.
H           := \#
DEV_BASE     = $(or $(APP_VERSION_NAME),$(call prop,APP_VERSION_NAME),$(shell sed -n 's/^$(H)$(H) \[\([0-9][^]]*\)\].*/\1/p' CHANGELOG.md | head -n1),0.1.0)
DEV_NAME     = $(DEV_BASE)-$(STAMP)
DEV_CODE     = $(shell printf '%s' '$(STAMP)' | cut -c3-10)
DEV_VERSION  = -PAPP_VERSION_CODE=$(DEV_CODE) -PAPP_VERSION_NAME="$(DEV_NAME)"
prop  = $(shell sed -n 's/^$(1)=//p' app.properties)
slug  = $(shell printf '%s' '$(1)' | sed 's/[^A-Za-z0-9]\+/-/g; s/^-//; s/-$$//' | tr 'A-Z' 'a-z')
name_contacts = $(or $(APP_NAME_CONTACTS),$(call prop,APP_NAME_CONTACTS),$(or $(APP_NAME),$(call prop,APP_NAME),DSI) Contacts)
name_social   = $(or $(APP_NAME_SOCIAL),$(call prop,APP_NAME_SOCIAL),$(or $(APP_NAME),$(call prop,APP_NAME),DSI) Social)

.DEFAULT_GOAL := help
.PHONY: help image check test lint dev dev-contacts dev-social debug install release adb-devices clean shell

help: ## List the available targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-12s %s\n", $$1, $$2}'

image: ## Build the Docker dev image (once, and after Dockerfile changes)
	docker compose build

check: ## Standard check: unit tests and lint
	$(GRADLE) :core:dsi:test testContactsDebugUnitTest testSocialDebugUnitTest lint lintSocialDebug

test: ## Unit tests only
	$(GRADLE) :core:dsi:test testContactsDebugUnitTest testSocialDebugUnitTest

lint: ## Android lint only (both flavors)
	$(GRADLE) lint lintSocialDebug

dev: dev-contacts dev-social ## Build both debug APKs into dist/ as <app-name>-<version>-<YYYYMMDDHHmm>.apk

# $(1) = flavor (as in the Gradle output path), $(2) = app name
apk = $(DIST)/$(call slug,$(2))-$(DEV_NAME).apk
copy_apk = mkdir -p $(DIST) && cp app/build/outputs/apk/$(1)/debug/app-$(1)-debug.apk "$(apk)" && echo "-> $(apk)"

dev-contacts: ## Build the Contacts debug APK into dist/
	$(GRADLE) $(DEV_VERSION) assembleContactsDebug
	$(call copy_apk,contacts,$(name_contacts))

dev-social: ## Build the Social debug APK into dist/
	$(GRADLE) $(DEV_VERSION) assembleSocialDebug
	$(call copy_apk,social,$(name_social))

debug: dev ## Alias of dev

install: ## Build and install the debug APK on a device/emulator
	$(GRADLE) $(DEV_VERSION) assembleContactsDebug installContactsDebug

release: ## Build the signed release APK and AAB (needs signing, see README)
	$(GRADLE) assembleContactsRelease bundleContactsRelease assembleSocialRelease bundleSocialRelease

adb-devices: ## List devices seen by adb inside the container
	$(RUN) adb devices

clean: ## Remove build outputs
	$(GRADLE) clean
	rm -rf $(DIST)

shell: ## Open a shell in the dev container
	$(RUN) bash
