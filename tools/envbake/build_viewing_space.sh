#!/usr/bin/env bash
# Recreate one of the four authored viewing spaces. Requires Blender, Python 3, and basisu on PATH.
# Usage: tools/envbake/build_viewing_space.sh harbor_drydock /path/to/scratch
set -euo pipefail

room=${1:?Provide the viewing space id}
work=${2:?Provide a scratch directory}
mkdir -p "$work"
work=$(cd "$work" && pwd)
root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"
case "$room" in
    grand_format|deco_palace)
        author=giant_cinemas
        groups='seat_core@896/3=chair_r02_c+00,seat_wing@896/3=chair_r02_c+07,stairs@1536/3=riser_,detail@2048/2=detail_,garden@1536/1:base+house=leaf_,vista@2048/2:base=outside_'
        options=(--instance-chairs --samples 32 --zone-size 768)
        ;;
    alpine_lake_house|harbor_drydock)
        author=everyday_places
        groups='furniture@2048/3=furn_,fittings@2048/2=detail_,stone@1536/3=stone_,shore@2048/2:base+house=exterior_,sky@2048/2:base=vista_'
        options=(--samples 36 --zone-size 800)
        ;;
    *)
        echo "Unknown viewing space: $room" >&2
        exit 2
        ;;
esac
scene="$work/$room.blend"
blender -b -t 5 --python-exit-code 4 -P "tools/envbake/scenes/$author.py" -- "$room" "$scene"
blender -b -t 5 --python-exit-code 4 -P tools/envbake/bake_layers.py -- "$scene" "$work" \
    --size 2048 --zone-samples 20 --margin 3 --density area --layers base,house,ambc \
    --groups "$groups" "${options[@]}"
python3 tools/envbake/glb_slim.py "$work/place_amb1.glb" "$work/union.glb"
python3 tools/envbake/glb_ktx2.py "$work/union.glb" "$work/packed.glb" --min 768 --level 1 --zstd 9 --jobs 1
cp "$work/packed.glb" "app/src/main/assets/env/$room.glb"
