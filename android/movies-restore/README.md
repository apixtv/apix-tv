Restored Movies UI (ui/), plugin engine (Plugs/), extractors/API (Core/, CoreLibrary/) from commit 876ff49e^.
Kept OUTSIDE app/src on purpose: they depend on the CloudStream library (com.lagradost.cloudstream3.*),
which must be wired as a standalone Gradle module before these sources are compiled. Move/Player/ (old Exo) is NOT restored.
