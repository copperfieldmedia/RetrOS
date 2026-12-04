package org.retros.console.emulation.runtime

import org.retros.console.emulation.catalog.CoreDescriptor

internal object NativeFirmwarePolicy {
    fun required(core: CoreDescriptor,options: Map<String,String>,extension: String?=null,present: (String)->Boolean={false}): List<org.retros.console.emulation.catalog.CoreFirmware> {
        if (core.id == "armsx2") {
            val selected = options["armsx2_bios"].takeUnless { it == "auto" || it == null }
                ?: ArmsxAssets.biosNames.firstOrNull(present) ?: ArmsxAssets.biosNames.first()
            return listOf(core.firmware.single { it.filename == selected })
        }
        return core.firmware.filter {
        it.required || (core.id=="geolith" && it.filename==if(options["geolith_system_type"]=="aes")"aes.zip" else "neogeo.zip") ||
            (core.id=="cemu" && extension in setOf("wud","wux") && it.filename=="keys.txt") ||
            (core.id=="gearsystem" && ((it.filename=="bios.sms" && options["gearsystem_bios_sms"]=="Enabled" && extension!="gg") ||
                (it.filename=="bios.gg" && options["gearsystem_bios_gg"]=="Enabled" && extension=="gg"))) ||
            (core.id=="eden" && extension!="nro" && it.filename=="prod.keys")
        }
    }
}
