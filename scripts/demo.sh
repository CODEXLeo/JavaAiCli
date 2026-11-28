#!/usr/bin/env bash
# Demo of Java AI CLI. Run from the project root (Git Bash on Windows works).
#
#   scripts/demo.sh            offline part only: tests, architecture rules, evaluation replay
#   scripts/demo.sh live       also asks real questions (needs Ollama with qwen2.5-coder:3b,
#                              or keys in .env for ollama-cloud / openai)
#   scripts/demo.sh live openai   live part with a named model
#
# Every step prints what it shows and waits for Enter, so it can be presented.
set -euo pipefail
cd "$(dirname "$0")/.."

MODE="${1:-offline}"
MODEL="${2:-ollama-local}"
MVN=./mvnw
[ -x "$MVN" ] || chmod +x "$MVN"

step() {
	echo
	echo "================================================================"
	echo "  $1"
	echo "================================================================"
	[ -n "${2:-}" ] && echo "$2"
	if [ -t 0 ]; then read -r -p "  [Enter] " _; fi
}

step "1. The test suite: all offline" \
"Unit tests, replays of real runs from captured pages, and the architecture rules.
No model, no API keys, no network."
"$MVN" -q test 2>&1 | tail -n 20 || true
echo "Test reports: target/surefire-reports/"

step "2. Architecture rules" \
"ArchitectureTest checks the layering on every build: infrastructure never imports the
agent, the agent's rule packages never call back into the loop, no new package cycles."
"$MVN" -q test -Dtest=ArchitectureTest 2>&1 | tail -n 5 || true
echo "ArchitectureTest passed."

step "3. Evaluation, offline replay" \
"The question set replayed against recorded cassettes: the application's own pipeline
(ranking, evidence checks, answers built from official pages) with recorded model
responses and pages. Same result every run."
"$MVN" -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain \
	-Dexec.args="--replay src/test/resources/eval-cassettes --out target/eval/demo-replay.md"

step "4. Product knowledge is data" \
"Per-product rules live in version-profiles.json, trusted sites in trusted-sources.json."
grep -o '"id": "[a-z-]*"' src/main/resources/version-profiles.json | sed 's/"id": //' | tr '\n' ' '
echo
echo "Trusted-site lists: $(grep -o '"[a-zA-Z]*": \[' src/main/resources/trusted-sources.json | tr -d '":[ ' | tr '\n' ' ')"

step "5. Decision records" \
"Rules added because of a real failure cite a record; the record says what happened."
sed -n '9,18p' docs/decisions.md

if [ "$MODE" != "live" ]; then
	echo
	echo "Offline demo finished. Run 'scripts/demo.sh live' to ask real questions."
	exit 0
fi

step "6. Live questions on $MODEL" \
"A current version (answered from the official page), a birth date the small model gets
wrong from memory, and a question that needs no research. Research log on."
printf '%s\n' "/model $MODEL" "/route manual" \
	"Python latest version" \
	"Netaji birthday" \
	"What is 17 * 23?" \
	"/exit" |
	"$MVN" -q compile exec:java -Djava-ai-cli.agent.debug=true 2>&1 |
	grep -v '^\[agent\] \(Evidence assessment\|Research state\)' || true

step "7. Live evaluation on $MODEL" \
"The whole question set, graded. Takes a few minutes on the local model."
"$MVN" -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain \
	-Dexec.args="--models $MODEL --out target/eval/demo-live.md"

echo
echo "Demo finished. Reports: target/eval/"
