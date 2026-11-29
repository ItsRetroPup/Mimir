package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChdPlannerTest {
    @Test
    fun plansDreamcastGdiAsCdChd() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry("dreamcast/Jet Set Radio.gdi", "Jet Set Radio.gdi"),
                RomEntry("dreamcast/Jet Set Radio track01.bin", "Jet Set Radio track01.bin"),
            ),
            system = ChdSystem.Dreamcast,
            discType = ChdDiscType.Cd,
            deleteOriginalFiles = false,
        )

        assertEquals(ToolMode.Converter, plan.mode)
        assertEquals(listOf("dreamcast/Jet Set Radio.chd"), plan.changes.map { it.detailPath })
        val operation = plan.operations.single() as FileOperation.ConvertToChd
        assertEquals("dreamcast/Jet Set Radio.gdi", operation.sourcePath)
        assertEquals(ChdDiscType.Cd, operation.discType)
        assertTrue(!operation.deleteOriginalFiles)
    }

    @Test
    fun filtersBySelectedSystemAndUsesDvdConversion() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry("ps2/Shadow of the Colossus.iso", "Shadow of the Colossus.iso"),
                RomEntry("ps2/Other Game.cue", "Other Game.cue"),
            ),
            system = ChdSystem.PlayStation2,
            discType = ChdDiscType.Dvd,
            deleteOriginalFiles = false,
        )

        assertEquals(1, plan.changes.size)
        assertEquals("ps2/Shadow of the Colossus.chd", plan.changes.single().detailPath)
        assertEquals(ChdDiscType.Dvd, (plan.operations.single() as FileOperation.ConvertToChd).discType)
    }

    @Test
    fun plansPs3IsoAsDvdChdAndLeavesItsDkeyAlone() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry("ps3/Demon's Souls.iso", "Demon's Souls.iso"),
                RomEntry("ps3/Demon's Souls.dkey", "Demon's Souls.dkey"),
            ),
            system = ChdSystem.PlayStation3,
            discType = ChdDiscType.Dvd,
            deleteOriginalFiles = true,
        )

        val operation = plan.operations.single() as FileOperation.ConvertToChd
        assertEquals("ps3/Demon's Souls.iso", operation.sourcePath)
        assertEquals("ps3/Demon's Souls.chd", operation.targetPath)
        assertEquals(ChdDiscType.Dvd, operation.discType)
    }

    @Test
    fun marksExistingChdForExplicitOverwriteSelection() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry("psp/Patapon.iso", "Patapon.iso"),
                RomEntry("psp/Patapon.chd", "Patapon.chd"),
            ),
            system = ChdSystem.PlayStationPortable,
            discType = ChdDiscType.Dvd,
            deleteOriginalFiles = true,
        )

        assertEquals(1, plan.changes.size)
        assertTrue(plan.changes.single().targetAlreadyExists)
        assertTrue(plan.conflicts.isEmpty())
    }

    @Test
    fun matchesExistingChdWithoutConsideringExtensionCase() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry("psp/Patapon.iso", "Patapon.iso"),
                RomEntry("psp/Patapon.CHD", "Patapon.CHD"),
            ),
            system = ChdSystem.PlayStationPortable,
            discType = ChdDiscType.Dvd,
            deleteOriginalFiles = false,
        )

        assertEquals("psp/Patapon.CHD", plan.changes.single().detailPath)
        assertTrue(plan.changes.single().targetAlreadyExists)
    }

    @Test
    fun carriesTheDeleteOriginalFilesChoiceIntoThePlan() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(RomEntry("psp/Patapon.iso", "Patapon.iso")),
            system = ChdSystem.PlayStationPortable,
            discType = ChdDiscType.Dvd,
            deleteOriginalFiles = true,
        )

        assertTrue((plan.operations.single() as FileOperation.ConvertToChd).deleteOriginalFiles)
    }

    @Test
    fun cueCompanionBinsAreNotSeparateConversionTargets() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry("dc/Sonic Adventure.cue", "Sonic Adventure.cue"),
                RomEntry("dc/Sonic Adventure (Track 1).bin", "Sonic Adventure (Track 1).bin"),
            ),
            system = ChdSystem.Dreamcast,
            discType = ChdDiscType.Cd,
            deleteOriginalFiles = false,
        )

        assertEquals(listOf("dc/Sonic Adventure.chd"), plan.changes.map { it.detailPath })
    }

    @Test
    fun leavesDreamcastCdiOutOfThePlanButCountsIt() {
        val entriesBySystem = mapOf(
            ChdSystem.Dreamcast to listOf(
                RomEntry("dc/Jet Set Radio.gdi", "Jet Set Radio.gdi"),
                RomEntry("dc/Shenmue.cdi", "Shenmue.cdi"),
                RomEntry("dc/Skies of Arcadia.CDI", "Skies of Arcadia.CDI"),
            ),
        )
        val plan = ChdPlanner.buildPlan(entriesBySystem, ChdDiscType.Cd, deleteOriginalFiles = false)

        assertEquals(listOf("dc/Jet Set Radio.chd"), plan.changes.map { it.detailPath })
        assertEquals(2, ChdPlanner.unconvertibleImageCount(entriesBySystem))
    }

    @Test
    fun carriesCueInputSizeIntoTheQueuedChange() {
        val plan = ChdPlanner.buildPlan(
            entries = listOf(
                RomEntry(
                    relativePath = "psx/Metal Gear Solid.cue",
                    fileName = "Metal Gear Solid.cue",
                    sizeBytes = 1_234_567L,
                ),
            ),
            system = ChdSystem.PlayStation1,
            discType = ChdDiscType.Cd,
            deleteOriginalFiles = false,
        )

        assertEquals(1_234_567L, plan.changes.single().sourceSizeBytes)
    }

    @Test
    fun plansEverySystemInOneScanWithItsOwnDiscType() {
        val plan = ChdPlanner.buildPlan(
            entriesBySystem = mapOf(
                ChdSystem.PlayStation1 to listOf(RomEntry("psx/Crash.cue", "Crash.cue")),
                ChdSystem.PlayStation2 to listOf(RomEntry("ps2/Okami.iso", "Okami.iso")),
                ChdSystem.PlayStationPortable to listOf(RomEntry("psp/Patapon.iso", "Patapon.iso")),
            ),
            ps2DiscType = ChdDiscType.Cd,
            deleteOriginalFiles = false,
        )

        val bySource = plan.operations.map { it as FileOperation.ConvertToChd }.associateBy { it.sourcePath }
        assertEquals(ChdDiscType.Cd, bySource.getValue("psx/Crash.cue").discType)
        assertEquals(ChdDiscType.Cd, bySource.getValue("ps2/Okami.iso").discType)
        assertEquals(ChdDiscType.Dvd, bySource.getValue("psp/Patapon.iso").discType)
        assertEquals(listOf("PS1", "PS2", "PSP"), plan.changes.map { it.detailLabel })
    }

    @Test
    fun dvdChoiceOnlyChangesPs2Games() {
        val ps2 = FileOperation.ConvertToChd("ps2/Okami.iso", "ps2/Okami.chd", ChdSystem.PlayStation2, ChdDiscType.Cd, false)
        val ps1 = FileOperation.ConvertToChd("psx/Crash.cue", "psx/Crash.chd", ChdSystem.PlayStation1, ChdDiscType.Cd, false)

        assertEquals(ChdDiscType.Dvd, (ChdPlanner.withPs2DiscType(ps2, ChdDiscType.Dvd) as FileOperation.ConvertToChd).discType)
        assertEquals(ChdDiscType.Cd, (ChdPlanner.withPs2DiscType(ps1, ChdDiscType.Dvd) as FileOperation.ConvertToChd).discType)
    }

    @Test
    fun onlyGdiAndCdiBelongToOneSystem() {
        // A .cue or .iso could be for several consoles, so they can't be matched without a system folder.
        assertEquals(mapOf("gdi" to ChdSystem.Dreamcast, "cdi" to ChdSystem.Dreamcast), ChdPlanner.extensionsWithOneSystem)
    }

    @Test
    fun gdiOutsideSystemFoldersIsPlannedAsDreamcast() {
        val entriesBySystem = ChdPlanner.groupBySignature(
            listOf(
                RomEntry("Crazy Taxi (USA)/Crazy Taxi (USA).gdi", "Crazy Taxi (USA).gdi"),
                RomEntry("Shenmue (USA)/Shenmue (USA).gdi", "Shenmue (USA).gdi"),
                RomEntry("Shenmue (USA)/Shenmue (USA).chd", "Shenmue (USA).chd"),
            ),
        )
        assertEquals(setOf(ChdSystem.Dreamcast), entriesBySystem.keys)

        val plan = ChdPlanner.buildPlan(entriesBySystem, ChdDiscType.Cd, deleteOriginalFiles = false)
        assertEquals(
            listOf("Crazy Taxi (USA)/Crazy Taxi (USA).chd", "Shenmue (USA)/Shenmue (USA).chd"),
            plan.changes.map { it.detailPath },
        )
        assertEquals(listOf(false, true), plan.changes.map { it.targetAlreadyExists })
        assertTrue(plan.operations.all { (it as FileOperation.ConvertToChd).discType == ChdDiscType.Cd })
    }

    @Test
    fun existingChdsAloneAreNotAPlan() {
        assertTrue(ChdPlanner.groupBySignature(listOf(RomEntry("Game/Game.chd", "Game.chd"))).isEmpty())
    }
}
