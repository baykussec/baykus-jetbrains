package io.baykus.jetbrains

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.util.messages.Topic

fun interface SettingsListener {
    fun changed()

    companion object {
        @JvmField
        val TOPIC: Topic<SettingsListener> = Topic.create("Baykus settings", SettingsListener::class.java)
    }
}

/** Kept for the whole application, never read from a project: a project must not choose where the token goes. */
@Service(Service.Level.APP)
@State(name = "Baykus", storages = [Storage("baykus.xml")])
class Settings : PersistentStateComponent<Settings.Data> {
    class Data {
        @JvmField var serverUrl: String = ""
        @JvmField var email: String = ""
    }

    private var data = Data()

    override fun getState() = data

    override fun loadState(state: Data) {
        data = state
    }

    val serverUrl get() = data.serverUrl
    val email get() = data.email

    /** A token belongs to the server it was made on. These touch the password safe: call off the UI thread. */
    fun token(serverUrl: String): String? = apiBase(serverUrl)?.let { PasswordSafe.instance.getPassword(key(it)) }

    fun signIn(serverUrl: String, email: String, token: String) {
        PasswordSafe.instance.setPassword(key(requireNotNull(apiBase(serverUrl))), token)
        data = Data().also { it.serverUrl = serverUrl; it.email = email }
        announce()
    }

    fun signOut() {
        apiBase(data.serverUrl)?.let { PasswordSafe.instance.setPassword(key(it), null) }
        data = Data().also { it.serverUrl = data.serverUrl }
        announce()
    }

    private fun announce() = ApplicationManager.getApplication().messageBus.syncPublisher(SettingsListener.TOPIC).changed()

    companion object {
        private fun key(base: String) = CredentialAttributes(generateServiceName("Baykus", base))

        fun get(): Settings = service()
    }
}
