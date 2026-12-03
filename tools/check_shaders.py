#!/usr/bin/env python3
"""Extract GLSL from Shaders.kt (resolving $CONST templates) and compile-check each with glslangValidator as GLSL ES 1.00."""
import re, subprocess, sys, tempfile, os
src = open(sys.argv[1]).read()
consts = dict(re.findall(r'(?:private )?const val (\w+) = """(.*?)"""', src, re.S))
def res(s): return re.sub(r'\$(\w+)', lambda m: res(consts[m.group(1)]), s)
pairs = {"QUAD": ("QUAD_VS", "QUAD_FS"), "FX": ("FX_VS", "FX_FS"), "PART": ("PART_VS", "PART_FS"), "LINE": ("LINE_VS", "LINE_FS"), "GRADE": ("GRADE_VS", "GRADE_FS")}
bad = 0; d = tempfile.mkdtemp()
for name, (vs, fs) in pairs.items():
    files = []
    for key, ext in ((vs, "vert"), (fs, "frag")):
        f = os.path.join(d, f"{key}.{ext}"); open(f, "w").write("#version 100\n" + res(consts[key])); files.append(f)
    r = subprocess.run(["glslangValidator", "-l"] + files, capture_output=True, text=True)  # -l links VS+FS (varying match)
    ok = r.returncode == 0
    bad += not ok
    print(f"{name:6} {'OK' if ok else 'FAIL'}"); 
    if not ok: print(r.stdout + r.stderr)
sys.exit(1 if bad else 0)
