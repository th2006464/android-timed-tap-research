#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
javac --release 8 -Xlint:-options -d "$classes" \
  app/src/main/java/com/foxtang/miaosha/AdvanceProbe.java \
  app/src/main/java/com/foxtang/miaosha/LocalAdb.java \
  app/src/main/java/com/foxtang/miaosha/TapSequence.java \
  app/src/main/java/com/foxtang/miaosha/TaskDraft.java \
  app/src/main/java/com/foxtang/miaosha/TapTask.java \
  app/src/main/java/com/foxtang/miaosha/TaskTime.java \
  app/src/test/java/com/foxtang/miaosha/LocalAdbTest.java \
  app/src/test/java/com/foxtang/miaosha/SequenceTest.java
java -cp "$classes" com.foxtang.miaosha.SequenceTest
java -cp "$classes" com.foxtang.miaosha.LocalAdbTest
