"""Independent byte check for the exact laboratory inputs. No application is loaded as code."""
import csv
import hashlib
import io
from pathlib import Path
import sqlite3
import sys
import zipfile

PROFILE = "https://api.orchid.example.org/v1/profile"
APK = {"res/xml/network_rules.xml": ["auth.orchid.example.org"],
       "resources.arsc": ["cdn.orchid.example.net", PROFILE],
       "classes.dex": ["wss://chat.orchid.example.org/lobby"]}
UNITY = ["https://orchid.example.org/api/config", "wss://orchid.example.org/lobby"]
EXPECTED = {
    "orchid.apk": APK,
    "orchid.xapk": {"base.apk!/" + key: values for key, values in APK.items()},
    "global-metadata.dat": {"@": UNITY},
    "OrchidMono.zip": {"Orchid_Data/Managed/Assembly-CSharp.dll": UNITY},
    "Native.dll": {"@": ["https://native.example.net/api"]},
    "Orchid.dll": {"@": [PROFILE]},
    "Orchid.exe": {"@": [PROFILE]},
    "orchid.jar": {"org/example/JavaSample.class": ["https://login.example.net/session"]},
}
APK_IDS = {
    "orchid.apk": ("org.example.orchid","4.2.0","Orchid Sample"),
    "calculator-10-foss-release.apk": ("org.fossify.math","1.4.0","Calculator"),
    "pfa-2048-release-v1.4.2.apk": ("org.secuso.privacyfriendly2048","1.4.2","2048"),
    "SGTPuzzles-2025-09-12-1919-23762278.apk": ("name.boyle.chris.sgtpuzzles","2025-09-12-1919-23762278","Puzzles"),
}
FORMATS = {"OrchidMono.zip":"ZIP", "global-metadata.dat":"IL2CPP", "Native.dll":"DLL",
           "orchid.xapk":"XAPK","orchid.jar":"JAR","Orchid.dll":".NET","Orchid.exe":".NET",
           **{key:"APK" for key in APK_IDS}}


def read_member(content, name):
    if name != "@":
        for segment in name.split("!/"):
            with zipfile.ZipFile(io.BytesIO(content)) as archive:
                if archive.getinfo(segment).file_size > (16 << 20):
                    raise ValueError("Unexpected size for ground truth")
                content = archive.read(segment)
    return content


def check(run, local):
    with (run / "clients.csv").open(encoding="utf-8-sig", newline="") as stream:
        samples = list(csv.DictReader(stream))
    assert {s["sample"] for s in samples} == FORMATS.keys() and len(samples) == len(FORMATS)
    total = hit = offsets = encodings = formats = packages = versions = labels = engines = 0
    for index, sample in enumerate(samples,1):
        name = sample["sample"]
        formats += sample["format"] == FORMATS[name]
        if name in ("OrchidMono.zip","global-metadata.dat"):
            wanted = "Unity Mono" if name.endswith("zip") else "Unity IL2CPP"
            engines += wanted in sample["engines"].split("|")
        db, = (run / "data" / ("sample"+str(index)) / "projects").glob("*/project.sqlite")
        conn = sqlite3.connect(db.resolve().as_uri() + "?mode=ro", uri=True)
        cache, sha = conn.execute("select id,sha from research_cache order by id desc limit 1").fetchone()
        assert sha == sample["sha256"]
        if name in APK_IDS:
            pkg, version, label = APK_IDS[name]
            fields = set(conn.execute("select label,value from observations where kind='METADATA' and cache=?", (cache,)))
            packages += ("android.package",pkg) in fields
            versions += any((key,version) in fields for key in ("android.versionName","android.versionName.resolved"))
            labels += any((key,label) in fields for key in ("android.label","android.label.resolved"))
        if name in EXPECTED:
            content = (local / name).read_bytes()
            assert hashlib.sha256(content).hexdigest() == sha
            for path, values in EXPECTED[name].items():
                leaf = read_member(content, path)
                codec = "utf-16le" if name in ("Orchid.dll","Orchid.exe","OrchidMono.zip") else "ascii"
                for value in values:
                    raw = value.encode(codec)
                    assert leaf.count(raw) == 1, (name,path,value)
                    pos = leaf.index(raw)
                    total += 1
                    rows = conn.execute("select byte_offset,length,encoding from observations where cache=? and path=? and kind='ENDPOINT' and value=?", (cache,path,value)).fetchall()
                    role = conn.execute("select 1 from inferred_roles where cache=? and value=?", (cache,value)).fetchone()
                    if rows and role:
                        hit += 1
                        offsets += any(p==pos and length==len(raw) for p,length,_ in rows)
                        encodings += any(enc.lower()==codec or (codec=="ascii" and enc in ("UTF-8","MUTF-8")) for _,_,enc in rows)
                    else:
                        print("MISS", name,path,value)
        conn.close()
    print(run, "formats",formats,len(samples),"Unity",engines,2,"APK",packages,versions,labels,4,
          "markers",hit,total,"offsets",offsets,hit,"encodings",encodings,hit)


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Run with assertions enabled")
    for folder in sys.argv[1:]:
        check(Path(folder), Path("out/dev4-corpus"))
