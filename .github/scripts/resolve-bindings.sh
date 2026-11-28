#!/usr/bin/env bash
# Download the PanamaGL bindings from maven.jzy3d.org before the build, with retries.
#
# The Maven repository of Jzy3D sometimes times out, or cuts a large download (the Mesa jar
# for Windows is about 150 MB) : Maven then fails the whole build. This script downloads each
# binding with dependency:get, retrying with a growing delay, so that the build finds them in
# the local repository.
#
# Usage : resolve-bindings.sh [attempts]   (from the root of panama-gl)
set -uo pipefail

attempts=${1:-5}
version=$(sed -n 's:^\t<version>\(.*\)</version>.*:\1:p' pom.xml | head -1)
if [ -z "$version" ]; then
  echo "::error::Cannot read the version of panama-gl in pom.xml"
  exit 1
fi

artifacts="panama-gl-bindings-linux panama-gl-bindings-macos panama-gl-bindings-windows panama-gl-bindings-glext"
case "${RUNNER_OS:-$(uname -s)}" in
  Windows|MINGW*|MSYS*|CYGWIN*)
    artifacts="$artifacts panama-gl-bindings-windows-freeglut panama-gl-bindings-windows-mesa" ;;
esac

repository="jzy3d-releases::default::https://maven.jzy3d.org/releases/"
for artifact in $artifacts; do
  for attempt in $(seq 1 "$attempts"); do
    if mvn --batch-mode --no-transfer-progress -q dependency:get \
        "-Dartifact=org.jzy3d:$artifact:$version" -Dtransitive=false \
        "-DremoteRepositories=$repository"; then
      echo "$artifact:$version downloaded"
      break
    fi
    if [ "$attempt" -eq "$attempts" ]; then
      echo "::error::$artifact:$version could not be downloaded after $attempts attempts"
      exit 1
    fi
    delay=$((attempt * 15))
    echo "::warning::$artifact:$version : attempt $attempt failed, retrying in ${delay}s"
    sleep "$delay"
  done
done
