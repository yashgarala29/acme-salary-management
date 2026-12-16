#!/usr/bin/env bash
set -euo pipefail

database_path=""
force_build=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --build|-b)
      force_build=true
      shift
      ;;
    --database-path|-d)
      if [[ $# -lt 2 ]]; then
        echo "Missing value for $1" >&2
        exit 1
      fi
      database_path="$2"
      shift 2
      ;;
    --help|-h)
      cat <<'EOF'
Usage: ./scripts/seed-demo.sh [--build] [--database-path PATH] [PATH]
EOF
      exit 0
      ;;
    -*)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
    *)
      if [[ -z "$database_path" ]]; then
        database_path="$1"
        shift
      else
        echo "Unexpected argument: $1" >&2
        exit 1
      fi
      ;;
  esac
done

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/.." && pwd)"
backend_dir="$repo_root/backend"
jar_path="$backend_dir/target/salary-management-0.0.1-SNAPSHOT.jar"

if [[ "$force_build" == "true" || ! -f "$jar_path" ]]; then
  (
    cd "$backend_dir"
    sh ./mvnw -q -DskipTests package
  )
fi

if [[ -n "$database_path" ]]; then
  export ACME_DB_PATH="$database_path"
fi

cd "$backend_dir"
exec java -jar "$jar_path" --spring.profiles.active=demo,seed --spring.main.web-application-type=none
