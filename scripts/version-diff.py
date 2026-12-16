#!/usr/bin/env python3 -I
"""Diffs the game members Arbor touches between two Minecraft server jars (the inner jars, e.g.
META-INF/versions/26.3/server-26.3.jar). Reads only javap output; no game code is copied.

  scripts/version-diff.py OLD_INNER_JAR NEW_INNER_JAR [--quick]   (--quick skips the slow Reflect.call name scan, ~3 min)

Checks (1) every HookPoint owner/method/descriptor, (2) every game class named in agent sources,
(3) every method name passed to Reflect.call(...): does the name still exist on some class.
Needs JAVA_HOME (or javap on PATH)."""
import os, re, subprocess, sys, zipfile, glob

AGENT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "agent", "src")
JAVAP = os.path.join(os.environ.get("JAVA_HOME", ""), "bin", "javap") if os.environ.get("JAVA_HOME") else "javap"


def sources():
    for p in glob.glob(AGENT + "/**/*.java", recursive=True):
        yield p, open(p, encoding="utf-8").read()


def hooks():
    """(owner, method, descriptor) of every HookPoint, with `"L" + CONST + ";"` string constants resolved."""
    out = set()
    text = "\n".join(s for _, s in sources())
    consts = dict(re.findall(r'static final String (\w+) = ("(?:[^"\\]|\\.)*");', text))
    consts = {k: v[1:-1] for k, v in consts.items()}

    def ev(expr):
        val = ""
        for part in re.findall(r'"((?:[^"\\]|\\.)*)"|(\w+)', expr):
            if part[1]:
                if part[1] not in consts:
                    return None
                val += consts[part[1]]
            else:
                val += part[0]
        return val

    for m in re.finditer(r'new HookPoint\(\s*([^,]+?),\s*([^,]+?),\s*((?:[^,"]|"[^"]*")+?),\s*(?:HookPoint\.)?At\.', text):
        o, me, d = (ev(g) for g in m.groups())
        if o and me and d and d.startswith("("):
            out.add((o, me, d))
    return sorted(out)


def classes():
    out = set()
    for _, s in sources():
        for m in re.finditer(r'"((?:net[./]minecraft|com[./]mojang)[A-Za-z0-9_/.$]*)"', s):
            n = m.group(1).replace(".", "/")
            if re.search(r'/[A-Z]', n):
                out.add(n)
    return sorted(out)


def reflect_names():
    out = set()
    for _, s in sources():
        for m in re.finditer(r'Reflect\.call\(\s*(?:[^,()]|\([^()]*\))+?,\s*"(\w+)"', s):
            out.add(m.group(1))
    return sorted(out)


def javap(jar, names):
    """{class: set of 'name+descriptor'}; missing classes are absent."""
    res = {}
    with zipfile.ZipFile(jar) as z:
        have = set(z.namelist())
    present = [n for n in names if n + ".class" in have]
    for i in range(0, len(present), 200):
        chunk = present[i:i + 200]
        p = subprocess.run([JAVAP, "-p", "-s", "-cp", jar] + [c.replace("/", ".") for c in chunk],
                           capture_output=True, text=True)
        cur, last = None, None
        for line in p.stdout.splitlines():
            m = re.match(r'^(?:\S+ )*?(?:class|interface|enum|record) ([\w.$]+)', line)
            if m and not line.startswith(" "):
                cur = m.group(1).replace(".", "/")
                res[cur] = set()
                continue
            if line.startswith("  ") and not line.startswith("    "):
                last = line.strip()
            elif line.strip().startswith("descriptor:") and cur is not None and last:
                d = line.split(":", 1)[1].strip()
                nm = re.search(r'([\w.$]+|<clinit>)\(', last)
                if nm:
                    n = nm.group(1)
                    if n == cur.replace("/", "."):
                        n = "<init>"
                    res[cur].add(n.rsplit(".", 1)[-1] + d)
                else:
                    fm = re.search(r'(\w+);$', last)
                    if fm:
                        res[cur].add("field " + fm.group(1) + ":" + d)
    return res


def all_member_names(jar):
    with zipfile.ZipFile(jar) as z:
        names = [n[:-6] for n in z.namelist() if n.endswith(".class") and n.startswith(("net/minecraft/", "com/mojang/"))
                 and not n.startswith(("net/minecraft/data/", "net/minecraft/gametest/"))]
    found = set()
    for i in range(0, len(names), 400):
        p = subprocess.run([JAVAP, "-p", "-cp", jar] + [c.replace("/", ".") for c in names[i:i + 400]],
                           capture_output=True, text=True)
        found.update(re.findall(r'(\w+)\(', p.stdout))
    return found


def main():
    old, new = sys.argv[1], sys.argv[2]
    hk, cl = hooks(), classes()
    owners = sorted({h[0] for h in hk} | set(cl))
    a, b = javap(old, owners), javap(new, owners)
    print("## Classes named in the agent (%d)" % len(cl))
    for c in cl:
        s = "same" if c in a and c in b else ("GONE in new" if c in a else ("absent in both" if c not in b else "new only"))
        if c in a and c in b and a[c] != b[c]:
            added, removed = sorted(b[c] - a[c]), sorted(a[c] - b[c])
            s = "members changed (+%d/-%d)" % (len(added), len(removed))
        if s != "same":
            print("- %s: %s" % (c, s))
    print("\n## Hook points (%d)" % len(hk))
    for o, m, d in hk:
        key = m + d
        ia, ib = key in a.get(o, ()), key in b.get(o, ())
        if o not in b:
            st = "CLASS GONE"
        elif ia and ib:
            st = "same"
        elif ia and not ib:
            alt = sorted(x for x in b[o] if x.startswith(m + "("))
            st = "SIGNATURE CHANGED -> " + ", ".join(alt) if alt else "METHOD GONE"
        elif not ia and ib:
            st = "new only"
        else:
            st = "missing in both (check pattern)"
        print("| %s | %s%s | %s |" % (o, m, d, st))
    if "--quick" in sys.argv:
        return
    print("\n## Reflect.call names (%d): present as a method name somewhere" % len(reflect_names()))
    na, nb = all_member_names(old), all_member_names(new)
    for n in reflect_names():
        if n in na and n not in nb:
            print("- %s: GONE (existed in old)" % n)
        elif n not in na and n not in nb:
            print("- %s: not found in either (mod/own method?)" % n)


main()
