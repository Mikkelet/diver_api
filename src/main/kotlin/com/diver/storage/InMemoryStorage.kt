package com.diver.storage

import com.diver.models.App
import com.diver.models.Deeplink
import com.diver.models.Organization
import java.util.concurrent.ConcurrentHashMap

object Storage {
    // OrgId to Org
    val organizations = ConcurrentHashMap<String, Organization>()
    val apps = ConcurrentHashMap<String, App>()
    val deeplinks = ConcurrentHashMap<String, Deeplink>()

    fun appsForOrg(organizationId: String) =
        apps.values.filter { it.organizationId == organizationId }

    fun deeplinksForApp(appId: String) =
        deeplinks.values.filter { it.appId == appId }
}
