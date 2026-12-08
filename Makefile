# Task entry point for the search-profile agent and its profile plugins (see README.md).

# ─── Build ───────────────────────────────────────────────────────────────────
VERSION ?= $(shell cat VERSION)
MVN ?= mvn
JAR := agent/target/search-profile-agent-$(VERSION).jar
PLUGIN_JARS := profiles/newspapers-semantic/target/search-profile-newspapers-semantic-$(VERSION).jar
POMS := pom.xml core/pom.xml agent/pom.xml profiles/newspapers-semantic/pom.xml
SMOKE_DIR := target/smoke

MAKEFLAGS += --no-print-directory
.DEFAULT_GOAL := help

.PHONY: help \
	build test check version-check smoke \
	format format-check lint \
	set-version tag-version \
	clean

help: ## Show this help
	@grep -E '^[a-zA-Z0-9_-]+:.*?## .*$$' $(MAKEFILE_LIST) | \
		awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-20s\033[0m %s\n", $$1, $$2}'

build: ## Build the shaded agent jar and the profile plugin jars
	$(MVN) -q -DskipTests install

test: ## Run the unit, plugin and agent-interception tests
	$(MVN) -q install

format: ## Format the Java sources (google-java-format, AOSP style)
	$(MVN) -q spotless:apply

format-check: ## Fail if any Java source is not formatted
	$(MVN) -q spotless:check

lint: ## Check length, nesting and complexity limits (checkstyle.xml)
	$(MVN) -q -fae checkstyle:check

version-check: ## Fail if any pom.xml and VERSION disagree
	@for pom in $(POMS); do \
		version=$$(sed -n '0,/<version>\(.*\)<\/version>/s//\1/p' $$pom | tr -d ' '); \
		[ "$$version" = "$(VERSION)" ] || { echo "$$pom version '$$version' != VERSION '$(VERSION)'"; exit 1; }; \
	done

check: version-check format-check lint test smoke ## Run every gate: versions, format, lint, tests, smoke

smoke: build ## Start JVMs with the built jars: bad config stays inert, the plugin directory loads
	@out=$$(java -javaagent:$(JAR)=/nonexistent/configuration.properties -version 2>&1); \
		echo "$$out" | grep -q "search-profile agent INERT" || { echo "$$out"; exit 1; }; \
		echo "smoke: jar loads, bad configuration leaves the JVM running"
	@rm -rf $(SMOKE_DIR) && mkdir -p $(SMOKE_DIR)/plugins && cp $(PLUGIN_JARS) $(SMOKE_DIR)/plugins/
	@printf '%s\n' 'search.profiles=newspapers_semantic' \
		'search.profiles.directory=$(CURDIR)/$(SMOKE_DIR)/plugins' \
		'search.profile.newspapers_semantic.type=newspapers_semantic' \
		'search.profile.newspapers_semantic.solr.url=http://127.0.0.1:1/solr/newspapers_semantic' \
		> $(SMOKE_DIR)/configuration.properties
	@out=$$(java -javaagent:$(JAR)=$(CURDIR)/$(SMOKE_DIR)/configuration.properties -version 2>&1); \
		echo "$$out" | grep -q "profiles=\[newspapers_semantic\]" || { echo "$$out"; exit 1; }; \
		echo "smoke: plugin jar loads from the plugin directory"

set-version: ## Set the version everywhere (requires VERSION=x.y.z)
	$(if $(filter command line,$(origin VERSION)),,$(error VERSION=x.y.z is required))
	echo "$(VERSION)" > VERSION
	for pom in $(POMS); do \
		sed -i '0,/<version>.*<\/version>/s//<version>$(VERSION)<\/version>/' $$pom; \
	done

tag-version: ## Force-(re)tag v$(VERSION) locally and on origin
	-git tag -d v$(VERSION)
	-git push origin :refs/tags/v$(VERSION)
	git tag v$(VERSION)
	git push origin v$(VERSION)

clean: ## Remove build output
	$(MVN) -q clean
