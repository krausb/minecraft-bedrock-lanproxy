#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
source_root="$(dirname "$script_dir")"
python_cmd=python3
path_separator=:

case "${OSTYPE:-}" in
    msys*|cygwin*)
        python_cmd=python
        path_separator=';'
        ;;
esac

if ! command -v "$python_cmd" >/dev/null 2>&1; then
    printf 'Python wurde nicht im PATH gefunden (%s).\n' "$python_cmd" >&2
    exit 1
fi

if [[ "$path_separator" == ';' ]]; then
    source_root="$(cygpath -w "$source_root")"
fi
python_paths="$source_root"

if [[ -d "$script_dir/.deps" ]]; then
    dependencies="$script_dir/.deps"
    if [[ "$path_separator" == ';' ]]; then
        dependencies="$(cygpath -w "$dependencies")"
    fi
    python_paths+="$path_separator$dependencies"
fi

export PYTHONPATH="$python_paths${PYTHONPATH:+$path_separator$PYTHONPATH}"
exec "$python_cmd" "$script_dir/lan_prototype.py" "$@"
