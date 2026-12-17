PROJECT      := aimathtutor
JAVA_VERSION := 25
MODULES      := # empty for a monolith
FRONTEND_DIR := .
DEVKIT := $(shell ./devkitw path)
ifeq ($(DEVKIT),)
$(error devkitw failed; see its message above)
endif
include .devkit/make/common.mk
include .devkit/make/java-maven.mk

.PHONY: build dev password regen-frontend release frontend-manifest test-scripts check-base-images

build: check ## build the app and its Docker images for this host (prompts for the image tag)
	@scripts/build.sh

dev: ## start Quarkus in dev mode (port 9001)
	@scripts/dev.sh

password: ## generate a bcrypt hash for seed data or an administrator reset
	@scripts/password.sh

regen-frontend: ## recreate package.json, pnpm-lock.yaml and pnpm-workspace.yaml from scratch at the current Vaadin version
	@scripts/regen-frontend.sh

release: ## pull from origin/main, test, make tag, and buildx-push multi-platform images
	@scripts/release.sh

# Builds install the frontend from the committed manifest, so refuse to build without one.
install: frontend-manifest
frontend-manifest:
	@bash -c '. scripts/lib/frontend.sh && require_frontend_manifest'

# The script tests need no Maven or network access, so they run before the Java tests.
# Each module is named, not discovered: discovery passes with no tests found on Python 3.11.
SCRIPT_TESTS := $(sort $(wildcard scripts/tests/test_*.py))
test: test-scripts
test-scripts: ## run the Python tests of the build scripts
	$(if $(SCRIPT_TESTS),,$(error no scripts/tests/test_*.py to run))
	@python3 -B -m unittest -v $(SCRIPT_TESTS)

check-base-images: ## check the Temurin bases' JAVA_VERSION and trusted roots (needs Docker with buildx, keytool, network)
	@python3 -P -B scripts/check_base_images.py
