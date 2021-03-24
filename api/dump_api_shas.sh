#!/bin/bash
# This script dumps the git SHAs of all commits inside api tracking directories.
# It can used by tools wanting to track API changes, and the primary original
# purpose is to verify verify all API change SHAs have been tracked by the
# server-side API-council tools.
#
# The only argument is used to specify a git commit range to filter by.
#
# Example invocation (API changes between O and P):
# frameworks/base/api/dump_api_shas.sh origin/oreo-dev..origin/pie-dev

range="$1"
if [[ $range != *..* ]]; then
    echo No range or invalid range specified, defaulting to all commits. >&2
    range=HEAD
fi

eecho() { echo $@ >&2 ; }

eecho -n building queryview...
{ source build/envsetup.sh && lunch aosp_arm64 && m queryview; } >/dev/null 2>&1 \
  || { eecho failed; exit 1; }
eecho "done"

# This finds the directories where the dependant java_sdk_libs are defined
bpdirs=$(
  bazel query --config=queryview --output=package \
    'kind(java_sdk_library, deps(//frameworks/base/api:frameworks-base-api-current.txt, 1))' 2>/dev/null
  echo frameworks/base/core # Not a java_sdk_library.
)

# Find relevant api subdirectories
apidirs=$(
  find $bpdirs -type f -name current.txt -path '*/api/*' \
    | xargs realpath --relative-to=$(pwd) | xargs dirname | sort
)

# Dump sorted SHAs of commits in these directories
{ for d in $apidirs; do
    ( cd $d
      for f in $(find . -name '*.txt'); do
        eecho "git --no-pager log --pretty=format:%H --no-merges --follow $range -- $f"
        git --no-pager log --pretty=format:%H --no-merges --follow $range -- $f
        echo # No trailing newline with --no-pager
      done
    )
done; } | sort | uniq
