package com.example.gymmanagement.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import com.google.android.material.button.MaterialButton
import com.example.gymmanagement.databinding.ActivityAuthBinding

class AuthActivity : DeskActivity() {
    private lateinit var binding: ActivityAuthBinding
    private var register = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (session.getLong("owner", 0) > 0) { open(); return }
        register = savedInstanceState?.getBoolean("register") == true
        binding = ActivityAuthBinding.inflate(layoutInflater); setContentView(binding.root); insets(binding.root); render()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putBoolean("register", register); super.onSaveInstanceState(outState) }
    private fun open() { startActivity(Intent(this, MainActivity::class.java)); finish() }
    private fun render() {
        binding.form.removeAllViews()
        binding.actions.removeAllViews()
        val f = Form(this, binding.form)
        f.box.addView(text("Gym Desk", 34f, true).apply { setPadding(0, dp(14), 0, 0) })
        f.note(if (register) "Create your local owner account" else "Sign in to your gym")
        val name = if (register) f.field("Full name") else null
        val email = f.field("Email", kind = EMAIL)
        val phone = if (register) f.field("Phone number", kind = PHONE) else null
        val password = f.field("Password", kind = PASSWORD)
        val confirmation = if (register) f.field("Confirm password", kind = PASSWORD) else null
        val error = text("", 14f).apply { visibility = View.GONE }
        binding.actions.addView(error)
        lateinit var submit: MaterialButton
        lateinit var switch: View
        submit = button(if (register) "Create account" else "Sign in", true) {
            val user = name?.value.orEmpty(); val contact = phone?.value.orEmpty(); val address = email.value; val pass = password.value
            if (register && pass != confirmation?.value) { confirmation?.error = "Passwords do not match"; return@button }
            val create = register
            submit.isEnabled = false; switch.isEnabled = false; error.visibility = View.GONE
            submit.text = if (create) "Creating account…" else "Signing in…"
            run({ if (create) repo.register(user, address, contact, pass) else repo.login(address, pass) }, { id ->
                session.edit().putLong("owner", id).apply(); com.example.gymmanagement.notifications.Reminders.schedule(applicationContext); open()
            }) { why ->
                error.text = why; error.visibility = View.VISIBLE; submit.isEnabled = true; switch.isEnabled = true
                submit.text = if (create) "Create account" else "Sign in"
            }
        }
        switch = button(if (register) "Back to sign in" else "Create an owner account") { register = !register; render() }
        binding.actions.addView(submit); binding.actions.addView(switch)
    }
}
