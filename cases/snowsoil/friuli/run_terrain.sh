#!/bin/bash
# Runs the Friuli case as an operational run, the terrain from GEOframe inputs (snowsoil_friuli_terrain.sim),
# from the root of the repository.
#   cases/snowsoil/friuli/run_terrain.sh
#   COLUMNS="1 4" cases/snowsoil/friuli/run_terrain.sh      (rows of the columns table of data/friuli.gpkg)
#   K=Sturm_1997 cases/snowsoil/friuli/run_terrain.sh       (sensitivity runs: K, STABILITY, SW, ALPHA as run_all.sh)
# Writes output/terrain[_<label>]/station_<n>/ (NetCDF, GEOtop-like CSV) and .../run.log.
set -euo pipefail
export LC_NUMERIC=C
# lower case, also with the bash 3.2 of macOS (no ${var,,})
lower() { printf '%s' "$1" | tr '[:upper:]' '[:lower:]'; }
ROOT=$(cd "$(dirname "$0")/../../.." && pwd)
CASE=$ROOT/cases/snowsoil/friuli
OMS=${OMS_JAR:-$HOME/.m2/repository/edu/colostate/omslab/oms/3.5.12/oms-3.5.12.jar}
cd "$ROOT"
# oms3.CLI leaves an empty workspace, <sim name>/out, in the current folder
trap 'find . -maxdepth 2 -path "./snowsoil_*" -type d -empty -delete' EXIT
# always compile: a stale target/classes would run old code
mvn -q -o compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt
CP="target/classes:$(cat target/cp.txt)"
for s in ${COLUMNS:-1 2 3 4}; do
  label="${ALPHA:+_alpha_$ALPHA}${STABILITY:+_${STABILITY// /_}}${SW:+_sw_$(lower "$SW")}${K:+_k_$(lower "$K")}"
  out="$CASE/output/terrain$(lower "$label")/station_$s"
  mkdir -p "$out"
  start=$SECONDS
  java -Dcolumn="$s" -Dstability="${STABILITY:-}" -DshortwavePenetration="${SW:-}" -DsnowConductivity="${K:-}" \
       -DalphaSnow="${ALPHA:-}" -Doms.prj="$CASE" -cp "$OMS:$CP" \
       oms3.CLI -r "$CASE/snowsoil_friuli_terrain.sim" > "$out/run.log" 2>&1
  # oms3.CLI exits with 0 even on an error
  if grep -q ">>>> Error" "$out/run.log"; then echo "station $s failed, see $out/run.log" >&2; exit 1; fi
  end=$SECONDS
  printf 'column %s: %d s, %s\n' "$s" "$((end - start))" \
         "$(grep "snowsoil: .* steps," "$out/run.log" || true)"
done
