package cl.erz.sailer.ui

import android.animation.ObjectAnimator
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.lifecycleScope
import cl.erz.sailer.R
import cl.erz.sailer.auth.LoginResult
import cl.erz.sailer.auth.SecureCredentialStore
import cl.erz.sailer.auth.UCursosAuthenticator
import cl.erz.sailer.databinding.ActivityLoginBinding
import cl.erz.sailer.settings.AppSettings
import cl.erz.sailer.ui.theme.Palette
import cl.erz.sailer.ui.theme.SeaView
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec
import com.google.android.material.progressindicator.IndeterminateDrawable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Sailer's own native login form. It never talks to u-cursos.cl directly -
 * it hands the entered username/password to [UCursosAuthenticator], which
 * drives a hidden WebView through the real login page. On success, the
 * credentials are saved with [SecureCredentialStore] so [HomeActivity] can
 * retry a login automatically later without asking again.
 */
class LoginActivity : SailerActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var credentialStore: SecureCredentialStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        credentialStore = SecureCredentialStore(this)

        val prefillUsername = intent.getStringExtra(EXTRA_PREFILL_USERNAME)
            ?: if (credentialStore.hasSavedCredentials()) credentialStore.read()?.username else null
        if (!prefillUsername.isNullOrEmpty()) {
            binding.usernameField.setText(prefillUsername)
        }
        if (intent.getBooleanExtra(EXTRA_SESSION_EXPIRED, false)) {
            binding.sessionExpiredBanner.visibility = View.VISIBLE
        }

        binding.loginButton.setOnClickListener { attemptLogin() }
        showSea(savedInstanceState == null)
    }

    /** The boat sails in from [WelcomeActivity], or just into view. */
    private fun showSea(arriving: Boolean) {
        val palette = Palette.of(this)
        val sea = binding.sea
        sea.palette = palette
        binding.appIcon.setImageResource(AppSettings.theme(this).icon)
        sea.phase = intent.getFloatExtra(EXTRA_SEA_PHASE, 0f)
        window.statusBarColor = palette.background
        WindowCompat.getInsetsController(window, binding.root).isAppearanceLightStatusBars = !palette.isDark

        // Hidden when the form needs its room: with the keyboard open, sideways, or with large text.
        binding.root.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val fits = binding.form.height <= bottom - top
            window.navigationBarColor = if (fits) SeaView.waterColor(palette) else palette.background
            sea.animate().alpha(if (fits) 1f else 0f).setDuration(150).start()
        }

        sea.scene = SCENE
        if (!arriving || !sea.moves) return
        sea.scene = SCENE.copy(boatX = -0.2f)
        sea.sailTo(SCENE, 1500, DecelerateInterpolator(1.6f))
        val density = resources.displayMetrics.density
        binding.form.children.filter { it.visibility == View.VISIBLE }.forEachIndexed { i, view ->
            view.alpha = 0f
            view.translationY = 50 * density
            view.animate().alpha(1f).translationY(0f).setStartDelay(150L + i * 70).setDuration(550)
                .setInterpolator(OvershootInterpolator(1.1f)).start()
        }
        binding.appIcon.scaleX = 0.2f
        binding.appIcon.scaleY = 0.2f
        binding.appIcon.rotation = -40f
        binding.appIcon.animate().scaleX(1f).scaleY(1f).rotation(0f).setDuration(800).setInterpolator(OvershootInterpolator(2.4f)).start()
    }

    private fun sailAway() {
        // Turning the phone now would start this screen over.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        binding.form.animate().alpha(0f).setStartDelay(0).setDuration(350).start()
        binding.sea.sailTo(SCENE.copy(boatX = 1.2f), 750, AccelerateInterpolator(1.4f), ::openMain)
    }

    private fun openMain() {
        startActivity(
            Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    private fun attemptLogin() {
        val username = binding.usernameField.text?.toString()?.trim().orEmpty()
        val password = binding.passwordField.text?.toString().orEmpty()

        if (username.isEmpty() || password.isEmpty()) {
            showError(getString(R.string.error_empty_fields))
            return
        }

        setLoading(true)
        lifecycleScope.launch {
            val result = UCursosAuthenticator(binding.authWebView).login(username, password, ::onSubmitted)
            setLoading(false)
            when (result) {
                is LoginResult.Success -> {
                    credentialStore.save(username, password)
                    binding.loginButton.isEnabled = false
                    sailAway()
                }

                is LoginResult.InvalidCredentials ->
                    showError(getString(R.string.error_invalid_credentials))

                is LoginResult.NetworkError ->
                    showError(getString(R.string.error_network))

                is LoginResult.Unexpected ->
                    showError(getString(R.string.error_unknown))
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        // Full sail ahead meanwhile.
        binding.sea.speed = if (loading) 5f else 1f
        binding.loginButton.setText(if (loading) R.string.login_loading else R.string.action_login)
        binding.loginButton.icon = if (loading) spinner() else null
        // In place of the notice, so that nothing moves.
        binding.storageNotice.visibility = if (loading) View.INVISIBLE else View.VISIBLE
        binding.loginStatus.visibility = if (loading) View.VISIBLE else View.GONE
        slowNotice?.cancel()
        if (loading) {
            binding.loginStatus.setText(R.string.login_connecting)
            WindowCompat.getInsetsController(window, binding.root).hide(WindowInsetsCompat.Type.ime())
        }
        binding.loginButton.isEnabled = !loading
        binding.usernameField.isEnabled = !loading
        binding.passwordField.isEnabled = !loading
        if (loading) binding.errorText.visibility = View.GONE
    }

    private var slowNotice: Job? = null

    /** A wrong password is only known by U-Cursos not letting us in for a while: say that it takes long. */
    private fun onSubmitted() {
        binding.loginStatus.setText(R.string.login_checking)
        slowNotice = lifecycleScope.launch {
            delay(SLOW_MILLIS)
            binding.loginStatus.setText(R.string.login_slow)
        }
    }

    private fun spinner(): Drawable {
        val spec = CircularProgressIndicatorSpec(this, null)
        val density = resources.displayMetrics.density
        spec.indicatorSize = (20 * density).toInt()
        spec.trackThickness = (2.5f * density).toInt()
        spec.indicatorInset = 0
        spec.indicatorColors = intArrayOf(Palette.of(this).onAccent)
        return IndeterminateDrawable.createCircularDrawable(this, spec)
    }

    private fun showError(message: String) {
        binding.errorText.text = message
        binding.errorText.visibility = View.VISIBLE
        ObjectAnimator.ofFloat(binding.errorText, View.TRANSLATION_X, 0f, -18f, 18f, -12f, 12f, -6f, 6f, 0f).setDuration(420).start()
    }

    companion object {
        const val EXTRA_PREFILL_USERNAME = "extra_prefill_username"
        const val EXTRA_SESSION_EXPIRED = "extra_session_expired"

        /** SeaView.phase, to continue the same water. */
        const val EXTRA_SEA_PHASE = "extra_sea_phase"

        /** Of waiting for the site's answer, before saying that it can take long. */
        private const val SLOW_MILLIS = 5_000L

        val SCENE = SeaView.Scene(water = 84f, boatX = 0.78f, boatSize = 60f, sky = 0f)
    }
}
