package io.baykus.jetbrains

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/** Settings → Tools → Baykus. Signing in and out act at once, so there is nothing to apply. */
class SettingsConfigurable : Configurable {
    override fun getDisplayName() = "Baykus"

    override fun createComponent(): JComponent {
        val address = JBTextField(Settings.get().serverUrl, 40)
        val token = JBPasswordField()
        val status = JBLabel(signedIn())
        val signIn = JButton("Sign In")
        val signOut = JButton("Sign Out")

        fun background(work: () -> String) {
            val modality = ModalityState.stateForComponent(status)
            signIn.isEnabled = false
            signOut.isEnabled = false
            ApplicationManager.getApplication().executeOnPooledThread {
                var text = "That did not work; see the IDE log"
                try {
                    text = work()
                } catch (e: ApiError) {
                    text = e.message ?: text
                } finally {
                    ApplicationManager.getApplication().invokeLater({
                        status.text = text
                        signIn.isEnabled = true
                        signOut.isEnabled = true
                    }, modality)
                }
            }
        }

        signIn.addActionListener {
            val url = address.text.trim()
            val value = String(token.password).trim()
            val base = apiBase(url)
            when {
                base == null -> status.text = "Enter an https:// address"
                value.isEmpty() -> status.text = "Enter a token"
                else -> background {
                    val email = Api(base, value).session().email
                    Settings.get().signIn(url, email, value)
                    "Signed in to Baykus as $email"
                }
            }
        }
        signOut.addActionListener {
            token.text = ""
            background {
                Settings.get().signOut()
                "Signed out"
            }
        }

        val buttons = JPanel().apply {
            add(signIn)
            add(signOut)
        }
        val form = FormBuilder.createFormBuilder()
            .addLabeledComponent("Server address:", address)
            .addLabeledComponent("Token:", token)
            .addTooltip("Create one in Baykus under Settings, Plugin tokens")
            .addComponent(buttons)
            .addComponent(status)
            .panel
        return JPanel(java.awt.BorderLayout()).apply { add(form, java.awt.BorderLayout.NORTH) }
    }

    private fun signedIn() = Settings.get().email.let { if (it.isEmpty()) "" else "Signed in to Baykus as $it" }

    override fun isModified() = false

    override fun apply() = Unit
}
