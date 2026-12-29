#!/bin/bash
# Compila il motore Syncthing dal sorgente ufficiale firmato e lo mette in app/src/main/jniLibs.
# I binari non stanno nel repository: questo script li ricrea. Syncthing è sotto MPL 2.0, con una sola
# modifica nostra, app/src/main/assets/syncthing-nat-lucchetto.patch: un router che non risponde non blocca più il motore.
# Uso: utils/motore-syncthing.sh CARTELLA_DI_LAVORO [abi...]     abi: arm64-v8a x86_64 armeabi-v7a x86
set -euo pipefail
VERSIONE=2.2.0
SORGENTE_SHA=52c5d17cb293e491485f284f4148cb9d0379c68c087179d350ee7bbb993b5540
CHIAVE=FBA2E162F2F44657B38F0309E5665F9BD5970C47
GO=1.27.5
GO_SHA=174b28eaedab04ef98bf14ee72d24122d14f66fcde618c76028b61d9f88fff91
API=24

qui=$(cd "$(dirname "$0")/.." && pwd); lavoro=$(realpath -m "$1"); shift
abi=("$@"); [ ${#abi[@]} -gt 0 ] || abi=(arm64-v8a x86_64)
ndk=${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/30.0.16248370/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$lavoro"/{dl,src,go}; cd "$lavoro/dl"

scarica() { [ -s "$2" ] || { curl -sSfL "$1" -o "$2.parte" && mv "$2.parte" "$2"; }; }
base=https://github.com/syncthing/syncthing/releases/download/v$VERSIONE
tar=syncthing-source-v$VERSIONE.tar.gz
scarica "$base/$tar" "$tar"; scarica "$base/$tar.asc" "$tar.asc"
scarica https://syncthing.net/release-key.txt release-key.txt
scarica "https://go.dev/dl/go$GO.linux-amd64.tar.gz" "go$GO.linux-amd64.tar.gz"
printf '%s  %s\n' $SORGENTE_SHA "$tar" $GO_SHA "go$GO.linux-amd64.tar.gz" | sha256sum -c -
portachiavi=$(mktemp -d); trap 'rm -rf "$portachiavi"' EXIT
gpg --homedir "$portachiavi" -q --import release-key.txt 2>/dev/null || true
# Il file ha due firme e la seconda chiave non è pubblicata con la prima: gpg esce con errore anche se
# quella attesa è valida. Conta il suo verdetto, non il codice d'uscita; una firma errata ferma tutto.
verdetto=$(gpg --homedir "$portachiavi" --status-fd 1 --verify "$tar.asc" "$tar" 2>/dev/null | tr -d '\0' || true)
if ! grep -aq "^\[GNUPG:\] VALIDSIG $CHIAVE " <<< "$verdetto" || grep -aqE "^\[GNUPG:\] (BADSIG|EXPSIG|EXPKEYSIG|REVKEYSIG) " <<< "$verdetto"; then
  echo "Firma del sorgente non valida"; exit 1
fi
echo "Firma del sorgente valida: $CHIAVE"

[ -x "$lavoro/go/go/bin/go" ] || tar -xzf "go$GO.linux-amd64.tar.gz" -C "$lavoro/go"
# Sempre da un sorgente appena estratto: niente residui di altre prove.
rm -rf "$lavoro/src/syncthing"; tar -xzf "$tar" -C "$lavoro/src"
cd "$lavoro/src/syncthing"
patch -p1 --forward --no-backup-if-mismatch < "$qui/app/src/main/assets/syncthing-nat-lucchetto.patch"
export PATH=$lavoro/go/go/bin:$PATH GOTOOLCHAIN=local GOPROXY=off GOPATH=$lavoro/gopath GOCACHE=$lavoro/gocache
export GOMAXPROCS=${THREAD:-4} GOFLAGS="-buildvcs=false -p=${THREAD:-4}"
export BUILD_HOST=ortix-file BUILD_USER=ortix SOURCE_DATE_EPOCH=0 EXTRA_LDFLAGS=-checklinkname=0
for a in "${abi[@]}"; do
  case $a in
    arm64-v8a) arch=arm64; cc=aarch64-linux-android;; x86_64) arch=amd64; cc=x86_64-linux-android;;
    armeabi-v7a) arch=arm; cc=armv7a-linux-androideabi;; x86) arch=386; cc=i686-linux-android;;
  esac
  CGO_ENABLED=1 go run build.go -goos android -goarch $arch -cc "$ndk/$cc$API-clang" \
    -version v$VERSIONE -no-upgrade build
  fuori=$qui/app/src/main/jniLibs/$a/libsyncthingnative.so
  mkdir -p "$(dirname "$fuori")"
  "$ndk/llvm-strip" --strip-unneeded -o "$fuori" syncthing; rm syncthing
  chmod 755 "$fuori"; sha256sum "$fuori"; stat -c '%s byte' "$fuori"
done
