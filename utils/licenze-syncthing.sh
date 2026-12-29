#!/bin/bash
# Raccoglie le licenze di ciò che è davvero collegato nel motore, per la pagina in «Informazioni».
# Uso: utils/licenze-syncthing.sh CARTELLA_DI_LAVORO     (dopo utils/motore-syncthing.sh)
set -euo pipefail
qui=$(cd "$(dirname "$0")/.." && pwd); lavoro=$(realpath "$1"); src=$lavoro/src/syncthing
fuori=$qui/app/src/main/assets/licenze-syncthing.txt; go=$lavoro/go/go
testo() { find "$1" -maxdepth 1 -type f \( -iname 'LICENSE*' -o -iname 'LICENCE*' -o -iname 'COPYING*' -o -iname 'NOTICE*' \) | sort; }
{
  printf '===== Syncthing\n\n'; cat "$src/LICENSE"
  printf '\n\n===== Go, libreria standard\n\n'; cat "$go/LICENSE"
  # Senza riferimenti a uno strip: l'elenco dei moduli resta nel binario.
  GOTOOLCHAIN=local "$go/bin/go" version -m "$qui/app/src/main/jniLibs/arm64-v8a/libsyncthingnative.so" |
    awk '$1=="dep"{print $2, $3}' | sort | while read -r modulo versione; do
      file=$(testo "$src/vendor/$modulo")
      [ -n "$file" ] || { echo "Manca la licenza di $modulo" >&2; exit 1; }
      printf '\n\n===== %s %s\n\n' "$modulo" "$versione"
      while read -r f; do cat "$f"; echo; done <<< "$file"
    done
} > "$fuori.parte"
mv "$fuori.parte" "$fuori"
echo "$(grep -c '^===== ' "$fuori") componenti, $(stat -c %s "$fuori") byte"
