#!/usr/bin/env bash
set -euo pipefail

# Installs a lightweight local Git pre-commit hook that runs fast repo hygiene,
# server syntax, and Android copy/security static checks before every commit.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOOK_PATH="${ROOT_DIR}/.git/hooks/pre-commit"

if [[ ! -d "${ROOT_DIR}/.git/hooks" ]]; then
  echo "ERROR: .git/hooks not found. Run 'git init' first." >&2
  exit 1
fi

cat > "${HOOK_PATH}" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(git rev-parse --show-toplevel)"
"${ROOT_DIR}/scripts/check.sh" --fast
EOF

chmod +x "${HOOK_PATH}"
echo "Installed Git pre-commit hook at ${HOOK_PATH}"
