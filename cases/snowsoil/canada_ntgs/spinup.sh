#!/bin/bash
# Spin-up of a Canadian case, as GEOtop's: the first year run N times, each from the state the previous one
# ended with, then the whole period from the state of the last one. No change to the component: the states
# are its restart states (restartPath, resumeFrom).
#   ./spinup.sh NTGS1_ERA5 5            output/NTGS1_ERA5_spinup5/ (and its .log)
#   FIRST_END=2021-09-01_00:00 ...      end of the year repeated (default); at 00:00 UTC, so that the
#                                       daily restart state falls on its last step
# Prints, after each repetition, the largest change of the soil temperature at the end of the year: the
# spin-up has converged when it is small. The diagnostics of the final run include the repetitions' steps.
set -euo pipefail
CASE=$(cd "$(dirname "$0")" && pwd)
c=${1:?usage: spinup.sh CASE N}
n=${2:?usage: spinup.sh CASE N}
first_end=${FIRST_END:-2021-09-01_00:00}
states="$CASE/output/${c}_spinup_states"
rm -rf "$states" && mkdir -p "$states"
resume=""
previous=""
for k in $(seq 1 "$n"); do
  LABEL=spinup_year SIM_OPTS="-DendDate=$first_end -DrestartPath=$states/run -DrestartInterval=86400 $resume" \
    "$CASE/run.sh" "$c" > /dev/null
  # the state of the last step: the latest of the daily states (their names grow with the time of the run)
  last="$states/run/$(ls "$states/run" | grep "\.bin$" | sort -t_ -k3 -n | tail -1)"
  mv "$last" "$states/year_$k.bin" && mv "${last%.bin}.forcing" "$states/year_$k.forcing"
  rm -rf "$states/run"
  resume="-DresumeFrom=$states/year_$k.bin"
  end=$(grep -v '^#' "$CASE/output/${c}_spinup_year/soilTz.csv" | tail -1)
  if [ -n "$previous" ]; then
    change=$(python3 -c "import sys; a=sys.argv[1].split(',')[2:]; b=sys.argv[2].split(',')[2:]; print('%.3g' % max(abs(float(x)-float(y)) for x, y in zip(a, b)))" "$previous" "$end")
    echo "$c: year $k of $n, largest change of the soil temperature at the end of the year $change K"
  else
    echo "$c: year $k of $n"
  fi
  previous=$end
done
rm -rf "$CASE/output/${c}_spinup_year" "$CASE/output/${c}_spinup_year.log"
LABEL=spinup$n SIM_OPTS="$resume" "$CASE/run.sh" "$c"
