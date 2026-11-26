# Shortcuts for building and checking the app.
# Locally every command runs inside Docker. On CI (no Docker wrapper) use: make <target> RUN=
# App parameters (APP_NAME, APP_ID, APP_URL, APP_VERSION_NAME, APP_VERSION_CODE) are read from the
# environment, so:  APP_URL=https://example.com make debug

RUN    ?= docker compose run --rm dev
GRADLE  = $(RUN) ./gradlew

# Debug APKs are copied to $(DIST)/<app-name>-<date>.apk (name from APP_NAME_<EDITION>, then app.properties).
STAMP ?= $(shell date +%Y%m%d-%H%M)
DIST  ?= dist
prop  = $(shell sed -n 's/^$(1)=//p' app.properties)
slug  = $(shell printf '%s' '$(1)' | sed 's/[^A-Za-z0-9]\+/-/g; s/^-//; s/-$$//' | tr 'A-Z' 'a-z')
name_contacts = $(or $(APP_NAME_CONTACTS),$(call prop,APP_NAME_CONTACTS),$(or $(APP_NAME),$(call prop,APP_NAME),DSI) Contacts)
name_social   = $(or $(APP_NAME_SOCIAL),$(call prop,APP_NAME_SOCIAL),$(or $(APP_NAME),$(call prop,APP_NAME),DSI) Social)

.DEFAULT_GOAL := help
.PHONY: help image check test lint debug install release adb-devices clean shell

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

debug: ## Build the debug APKs into dist/ as <app-name>-<date>.apk
	$(GRADLE) assembleContactsDebug assembleSocialDebug
	mkdir -p $(DIST)
	cp app/build/outputs/apk/contacts/debug/app-contacts-debug.apk "$(DIST)/$(call slug,$(name_contacts))-$(STAMP).apk"
	cp app/build/outputs/apk/social/debug/app-social-debug.apk "$(DIST)/$(call slug,$(name_social))-$(STAMP).apk"

install: ## Build and install the debug APK on a device/emulator
	$(GRADLE) assembleContactsDebug installContactsDebug

release: ## Build the signed release APK and AAB (needs signing, see README)
	$(GRADLE) assembleContactsRelease bundleContactsRelease assembleSocialRelease bundleSocialRelease

adb-devices: ## List devices seen by adb inside the container
	$(RUN) adb devices

clean: ## Remove build outputs
	$(GRADLE) clean
	rm -rf $(DIST)

shell: ## Open a shell in the dev container
	$(RUN) bash
