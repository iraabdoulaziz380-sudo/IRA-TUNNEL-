#!/usr/bin/env bash
set -euo pipefail

SING_BOX_VERSION="v1.14.8"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
WORK_DIR="${ROOT_DIR}/.build-libbox"
OUT_AAR="${ROOT_DIR}/app/libs/libbox.aar"

echo "==> Vérification de l'environnement pour compiler libbox (${SING_BOX_VERSION})"
command -v go >/dev/null 2>&1 || { echo "ERREUR: Go 1.26+ est requis (https://go.dev/dl/)."; exit 1; }
command -v java >/dev/null 2>&1 || { echo "ERREUR: OpenJDK 17 est requis."; exit 1; }
command -v git >/dev/null 2>&1 || { echo "ERREUR: git est requis."; exit 1; }

if [ -z "${ANDROID_NDK_HOME:-}" ] && [ -z "${ANDROID_HOME:-}" ]; then
  echo "ERREUR: Définissez ANDROID_NDK_HOME (NDK r28 recommandé) et ANDROID_HOME."
  exit 1
fi

echo "==> Installation de gomobile/gobind v0.1.13..."
go install -v github.com/sagernet/gomobile/cmd/gomobile@v0.1.13
go install -v github.com/sagernet/gomobile/cmd/gobind@v0.1.13
export PATH="$PATH:$(go env GOPATH)/bin"

mkdir -p "${ROOT_DIR}/app/libs"
rm -rf "${WORK_DIR}"
git clone --depth 1 --branch "${SING_BOX_VERSION}" https://github.com/SagerNet/sing-box.git "${WORK_DIR}"

pushd "${WORK_DIR}" >/dev/null
echo "==> Compilation de libbox.aar (ABIs: arm64-v8a, armeabi-v7a, x86, x86_64)..."
go run ./cmd/internal/build_libbox -target android -platform android
cp -f libbox.aar "${OUT_AAR}"
popd >/dev/null

rm -rf "${WORK_DIR}"
echo "==> Succès : ${OUT_AAR} généré."
ls -lh "${OUT_AAR}"
