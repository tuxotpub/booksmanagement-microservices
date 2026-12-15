#!/usr/bin/env bash
# SessionStart: make Maven use a JDK >= 25 (the build targets Java 25) when the default java is older.
# Writes JAVA_HOME/PATH to $CLAUDE_ENV_FILE, which Claude Code sources before each Bash command.
set -u
required=25

major_of() { # $1 = JAVA_HOME candidate
  local rel="$1/release" v
  [ -r "$rel" ] || return 1
  v=$(sed -n 's/^JAVA_VERSION="\([0-9]*\).*/\1/p' "$rel")
  [ -n "$v" ] && echo "$v"
}

current_ok() {
  local v
  if [ -n "${JAVA_HOME:-}" ]; then v=$(major_of "$JAVA_HOME"); else
    v=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.specification.version = \([0-9]*\).*/\1/p')
  fi
  [ -n "${v:-}" ] && [ "$v" -ge "$required" ]
}

current_ok && exit 0

best="" best_v=0
for d in "$HOME"/.jdks/* "$HOME"/.sdkman/candidates/java/* /usr/lib/jvm/* /opt/java/*; do
  [ -d "$d" ] || continue
  v=$(major_of "$d") || continue
  if [ "$v" -ge "$required" ] && [ "$v" -gt "$best_v" ]; then best="$d" best_v="$v"; fi
done

if [ -z "$best" ]; then
  echo "No JDK >= $required found (~/.jdks, sdkman, /usr/lib/jvm). Maven builds will fail with 'release version $required not supported'."
  exit 0
fi

if [ -n "${CLAUDE_ENV_FILE:-}" ]; then
  printf 'export JAVA_HOME=%q\nexport PATH="$JAVA_HOME/bin:$PATH"\n' "$best" >> "$CLAUDE_ENV_FILE"
fi
echo "JAVA_HOME set to $best (JDK $best_v) for this session."
