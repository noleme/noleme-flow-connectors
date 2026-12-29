#!/bin/sh
# Copies the files of store/ to the buckets that they are named after, once the store answers.
set -e
store=http://localhost:8333
send() { curl -fsS --aws-sigv4 aws:amz:us-east-1:s3 --user "$AWS_ACCESS_KEY_ID:$AWS_SECRET_ACCESS_KEY" "$@"; }
tries=0
# The last of the buckets that it makes at its start
until send -o /dev/null "$store/lake" 2>/dev/null; do
  tries=$((tries + 1)); [ $tries -lt 60 ] || { echo "the store doesn't answer" >&2; exit 1; }
  sleep 1
done
cd /services/store
find . -type f ! -name '.*' | sed 's|^\./||' | while read -r file; do send -o /dev/null -T "$file" "$store/$file"; done
