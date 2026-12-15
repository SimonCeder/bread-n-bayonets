#!/usr/bin/env bash
# Bread and Bayonets. Java 21, no external dependencies.
#   ./run.sh build     compile everything under src/ into out/
#   ./run.sh selftest  build, then run the core self-test
#   ./run.sh play      build, then open the Swing UI ([--seed N] [--side russian] [--omniscient])
#   ./run.sh preview   build, then write preview.png of the start position (headless)
#   ./run.sh uismoke   build, then run the headless UI smoke test
#   ./run.sh aitest    build, then run the AI/simulation checks
#   ./run.sh sim       headless AI vs AI ([seed] [--trace|--events|--decisions] | --seeds N)
#   ./run.sh measure   the measurements behind docs/MEASUREMENTS.md
set -euo pipefail
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ] && [ -x "$HOME/workspace/tools/jdk21/bin/javac" ]; then
  export JAVA_HOME="$HOME/workspace/tools/jdk21"
fi
[ -n "${JAVA_HOME:-}" ] && export PATH="$JAVA_HOME/bin:$PATH"
build() {
  mkdir -p out
  # shellcheck disable=SC2046
  javac -encoding UTF-8 -d out $(find src -name '*.java')
}
case "${1:-selftest}" in
  build) build ;;
  selftest) build; java -cp out com.breadandbayonets.test.SelfTest ;;
  play) shift; build; java -cp out com.breadandbayonets.ui.Main "$@" ;;
  preview) shift; build; java -Djava.awt.headless=true -cp out com.breadandbayonets.ui.Preview "$@" ;;
  uismoke) shift; build; java -Djava.awt.headless=true -cp out com.breadandbayonets.ui.UiSmokeTest "$@" ;;
  aitest) build; java -cp out com.breadandbayonets.test.AiSelfTest ;;
  sim) shift; build; java -cp out com.breadandbayonets.tools.Sim "$@" ;;
  measure) shift; build; java -cp out com.breadandbayonets.tools.Measurements "$@" ;;
  *) echo "usage: $0 [build|selftest|play|preview|uismoke|aitest|sim|measure]" >&2; exit 2 ;;
esac
