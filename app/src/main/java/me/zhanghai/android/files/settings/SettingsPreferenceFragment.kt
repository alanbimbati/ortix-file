/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.os.Build
import android.os.Bundle
import androidx.preference.Preference
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Strada
import it.ortix.file.motore.ImpostazioniMotore
import it.ortix.file.ui.CentroActivity
import it.ortix.file.ui.SezioneCentro
import me.zhanghai.android.files.R
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.theme.custom.ThemeColor
import me.zhanghai.android.files.theme.night.NightMode
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.ui.PreferenceFragmentCompat

private const val AVANZATE_APERTE = "ortix_avanzate_aperte"

class SettingsPreferenceFragment : PreferenceFragmentCompat() {
    private lateinit var localePreference: LocalePreference
    private var advancedOpen = false

    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.settings)

        collegaCentro()
        advancedOpen = savedInstanceState?.getBoolean(AVANZATE_APERTE) == true
        mostraAvanzate()
        findPreference<Preference>("ortix_avanzate")!!.setOnPreferenceClickListener {
            advancedOpen = true
            mostraAvanzate()
            true
        }

        localePreference = preferenceScreen.findPreference(getString(R.string.pref_key_locale))!!
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            localePreference.setApplicationLocalesPre33 = { locales ->
                val activity = requireActivity() as SettingsActivity
                activity.setApplicationLocalesPre33(locales)
            }
        }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val viewLifecycleOwner = viewLifecycleOwner
        // The following may end up passing the same lambda instance to the observer because it has
        // no capture, and result in an IllegalArgumentException "Cannot add the same observer with
        // different lifecycles" if activity is finished and instantly started again. To work around
        // this, always use an instance method reference.
        // https://stackoverflow.com/a/27524543
        //Settings.THEME_COLOR.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        //Settings.MATERIAL_DESIGN_3.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        //Settings.NIGHT_MODE.observe(viewLifecycleOwner) { NightModeHelper.sync() }
        //Settings.BLACK_NIGHT_MODE.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        Settings.THEME_COLOR.observe(viewLifecycleOwner, this::onThemeColorChanged)
        Settings.MATERIAL_DESIGN_3.observe(viewLifecycleOwner, this::onMaterialDesign3Changed)
        Settings.COLORI_TELEFONO.observe(viewLifecycleOwner, this::onColoriTelefonoChanged)
        Settings.NIGHT_MODE.observe(viewLifecycleOwner, this::onNightModeChanged)
        Settings.BLACK_NIGHT_MODE.observe(viewLifecycleOwner, this::onBlackNightModeChanged)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putBoolean(AVANZATE_APERTE, advancedOpen)
    }

    /** Le voci di sincronizzazione portano alla parte giusta del centro, con gli stessi comandi. */
    private fun collegaCentro() {
        mapOf(
            "ortix_cartelle" to SezioneCentro.CARTELLE,
            "ortix_dispositivi" to SezioneCentro.DISPOSITIVI,
            "ortix_condizioni" to SezioneCentro.CONDIZIONI,
            "ortix_tecniche" to SezioneCentro.AVANZATE
        ).forEach { (key, section) ->
            findPreference<Preference>(key)!!.setOnPreferenceClickListener {
                startActivity(CentroActivity.intent(requireContext(), section))
                true
            }
        }
    }

    private fun mostraAvanzate() {
        findPreference<Preference>("ortix_avanzate")!!.isVisible = !advancedOpen
        findPreference<Preference>("ortix_avanzate_voci")!!.isVisible = advancedOpen
    }

    /** Le condizioni di adesso, lette da dove le tiene il motore. */
    private fun riassumiCondizioni(): String {
        if (Centro(requireContext()).strada == Strada.ESTERNA) {
            return getString(R.string.ortix_impostazioni_esterna)
        }
        val rules = ImpostazioniMotore(requireContext()).regole
        return listOfNotNull(
            getString(R.string.ortix_impostazioni_wifi).takeIf { rules.soloWifi },
            getString(R.string.ortix_impostazioni_carica).takeIf { rules.soloInCarica },
            getString(R.string.ortix_impostazioni_risparmio).takeIf { rules.fermoInRisparmio }
        ).joinToString(", ").ifEmpty { getString(R.string.ortix_impostazioni_sempre) }
            .replaceFirstChar { it.uppercase() }
    }

    private fun onThemeColorChanged(themeColor: ThemeColor) {
        CustomThemeHelper.sync()
    }

    private fun onMaterialDesign3Changed(isMaterialDesign3: Boolean) {
        CustomThemeHelper.sync()
    }

    private fun onColoriTelefonoChanged(coloriTelefono: Boolean) {
        CustomThemeHelper.sync()
    }

    private fun onNightModeChanged(nightMode: NightMode) {
        NightModeHelper.sync()
    }

    private fun onBlackNightModeChanged(blackNightMode: Boolean) {
        CustomThemeHelper.sync()
    }

    override fun onResume() {
        super.onResume()

        findPreference<Preference>("ortix_condizioni")!!.summary = riassumiCondizioni()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Refresh locale preference summary because we aren't notified for an external change
            // between system default and the locale that's the current system default.
            localePreference.notifyChanged()
        }
    }
}
