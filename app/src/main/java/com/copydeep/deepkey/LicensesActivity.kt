package com.copydeep.deepkey

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Secondary screen presenting DeepKey's open-source license, JNI bridge attribution,
 * statically linked C++ libraries, and bundled language/emoji/kaomoji datasets,
 * with offline full-text license viewing.
 */
class LicensesActivity : AppLocaleActivity() {

    private data class LicenseItem(
        val titleRes: Int,
        val badge: String,
        val descRes: Int,
        val assetFileName: String,
    )

    private data class LicenseSection(
        val headerRes: Int,
        val items: List<LicenseItem>,
        val footerRes: Int? = null,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ios_subpage)

        IosScreenChrome.bindSubpageTopBar(this, R.string.licenses_title)
        IosScreenChrome.applySubpageWindowInsets(
            root = findViewById(R.id.subpage_root),
            content = findViewById(R.id.subpage_sections),
        )
        populateSections()
    }

    private fun populateSections() {
        val container = findViewById<LinearLayout>(R.id.subpage_sections)
        val inflater = LayoutInflater.from(this)

        container.addView(IosScreenChrome.createIntroCard(this, getString(R.string.licenses_intro)))

        for (section in SECTIONS) {
            container.addView(
                IosScreenChrome.createSectionHeader(
                    context = this,
                    text = getString(section.headerRes),
                ),
            )

            val card = IosScreenChrome.createCardGroup(this)
            section.items.forEachIndexed { index, item ->
                if (index > 0) {
                    card.addView(IosScreenChrome.createCardDivider(this))
                }
                val row = inflater.inflate(R.layout.item_license_row, card, false)
                row.setBackgroundResource(IosScreenChrome.rowRippleRes(index, section.items.size))
                row.findViewById<TextView>(R.id.license_item_title).setText(item.titleRes)
                row.findViewById<TextView>(R.id.license_item_badge).text = item.badge
                row.findViewById<TextView>(R.id.license_item_desc).setText(item.descRes)
                row.setOnClickListener { openLicenseDialog(item) }
                card.addView(row)
            }
            container.addView(card)

            section.footerRes?.let { footerRes ->
                container.addView(
                    IosScreenChrome.createSectionFooter(
                        context = this,
                        text = getString(footerRes),
                    ),
                )
            }
        }
    }

    private fun openLicenseDialog(item: LicenseItem) {
        val text = readBundledLicense(item.assetFileName)
        if (text == null) {
            Toast.makeText(this, R.string.licenses_read_failed, Toast.LENGTH_SHORT).show()
            return
        }
        showManagedDialog {
            IosScreenChrome.showIosTextViewerDialog(
                context = this,
                title = getString(item.titleRes),
                subtitle = item.badge,
                body = text,
            )
        }
    }

    private fun readBundledLicense(fileName: String): String? =
        runCatching {
            assets.open("licenses/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()

    private companion object {
        val SECTIONS = listOf(
            LicenseSection(
                headerRes = R.string.licenses_section_project,
                items = listOf(
                    LicenseItem(
                        titleRes = R.string.license_item_deepkey_title,
                        badge = "GPL-3.0",
                        descRes = R.string.license_item_deepkey_desc,
                        assetFileName = "deepkey-GPL-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_wmkeyboard_title,
                        badge = "MIT",
                        descRes = R.string.license_item_wmkeyboard_desc,
                        assetFileName = "wmkeyboard-MIT.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_androidx_kotlin_title,
                        badge = "Apache-2.0",
                        descRes = R.string.license_item_androidx_kotlin_desc,
                        assetFileName = "apache-2.0.txt",
                    ),
                ),
            ),
            LicenseSection(
                headerRes = R.string.licenses_section_chinese,
                items = listOf(
                    LicenseItem(
                        titleRes = R.string.license_item_rime_ice_title,
                        badge = "GPL-3.0",
                        descRes = R.string.license_item_rime_ice_desc,
                        assetFileName = "rime-ice-GPL-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_librime_title,
                        badge = "BSD-3-Clause",
                        descRes = R.string.license_item_librime_desc,
                        assetFileName = "librime-BSD-3-Clause.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_leveldb_title,
                        badge = "BSD-3-Clause",
                        descRes = R.string.license_item_leveldb_desc,
                        assetFileName = "leveldb-BSD-3-Clause.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_marisa_title,
                        badge = "BSD-2-Clause",
                        descRes = R.string.license_item_marisa_desc,
                        assetFileName = "marisa-trie-BSD-2-Clause.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_opencc_title,
                        badge = "Apache-2.0",
                        descRes = R.string.license_item_opencc_desc,
                        assetFileName = "opencc-Apache-2.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_yaml_title,
                        badge = "MIT",
                        descRes = R.string.license_item_yaml_desc,
                        assetFileName = "yaml-cpp-MIT.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_boost_title,
                        badge = "BSL-1.0",
                        descRes = R.string.license_item_boost_desc,
                        assetFileName = "boost-BSL-1.0.txt",
                    ),
                ),
            ),
            LicenseSection(
                headerRes = R.string.licenses_section_datasets,
                items = listOf(
                    LicenseItem(
                        titleRes = R.string.license_item_ngram_title,
                        badge = "CC BY 3.0",
                        descRes = R.string.license_item_ngram_desc,
                        assetFileName = "english-ngram-CC-BY-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_unicode_title,
                        badge = "Unicode",
                        descRes = R.string.license_item_unicode_desc,
                        assetFileName = "unicode-data-license.txt",
                    ),
                ),
                footerRes = R.string.licenses_footer_assets,
            ),
        )
    }
}
