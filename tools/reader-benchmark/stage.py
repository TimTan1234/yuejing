"""Stage a disposable, isolated Android 12+ benchmark build from a Git revision."""
from pathlib import Path
import argparse
import shutil
import subprocess

here = Path(__file__).resolve().parent
root = here.parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("revision")
parser.add_argument("destination", type=Path)
args = parser.parse_args()
dest = args.destination.resolve()
dest.mkdir(parents=True, exist_ok=False)
rev = subprocess.check_output(["git", "rev-parse", "--verify", args.revision + "^{commit}"], cwd=root, text=True).strip()
with (dest / "src.tar").open("wb") as out:
    subprocess.run(["git", "archive", rev, "android"], cwd=root, stdout=out, check=True)
subprocess.run(["tar", "-xf", "src.tar"], cwd=dest, check=True)
(dest / "src.tar").unlink()
src = dest / "android"
sdk = next((x for x in (root / "android/local.properties").read_text().splitlines() if x.startswith("sdk.dir=")), "")
(src / "local.properties").write_text(sdk + "\n")

def patch(path, before, after):
    text = path.read_text()
    if text.count(before) != 1:
        raise ValueError(f"Unexpected source in {path}: {before}")
    path.write_text(text.replace(before, after))

app = next((src / "app/src/main").rglob("MainActivity.kt"))
reader = next((src / "feature/reader/src/main").rglob("ReaderCanvasView.kt"))
patch(src / "app/build.gradle.kts", 'applicationId = "com.yuejing.reader"', 'applicationId = "com.yuejing.reader.perftest"')
patch(app, "    override fun onCreate", """    @Inject lateinit var importer: com.yuejing.reader.core.data.BookImportRepository
    @Inject lateinit var prefs: com.yuejing.reader.core.datastore.ReaderSettingsDataSource

    override fun onCreate""")
patch(app, "        val preferences =", "        window.decorView.post { BenchDriver(this).start() }\n        val preferences =")
patch(reader, "        val curr = currBitmap ?: return", """        val curr = currBitmap ?: return
        triple.curr?.let { BenchProbe.drawn(it.chapterIndex, it.pageIndex, it.page.rawStart) }""")
patch(reader, "        super.onDetachedFromWindow()", "        BenchProbe.attached = false\n        super.onDetachedFromWindow()")
patch(reader.with_name("ReaderScreen.kt"), "    val brandName = stringResource", """    androidx.compose.runtime.SideEffect { BenchProbe.menu = uiState.isMenuVisible }
    val brandName = stringResource""")
shutil.copy(here / "BenchProbe.kt", reader.parent)
shutil.copy(here / "BenchDriver.kt", app.parent)
(dest / "revision").write_text(rev + "\n")
