package com.intellij.plugin.applescript.test.parsing

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.plugin.applescript.lang.dictionary.index.SdefIndexService
import com.intellij.plugin.applescript.lang.dictionary.project.AppleScriptProjectDictionaryService
import com.intellij.plugin.applescript.lang.ide.sdef.AppleScriptSystemDictionaryRegistryService
import com.intellij.plugin.applescript.lang.sdef.ApplicationDictionary
import com.intellij.plugin.applescript.test.sdef.buildTestDictionary
import com.intellij.testFramework.ParsingTestCase
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.replaceService
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import java.io.File

class DictionariesRandomParsingTestCase : AbstractParsingFixtureTestCase() {
    override fun getMyTargetDirectoryPath(): String = "dictionaries_random"

    override fun beforeFixturesConfigured() {
        project
            .getService(AppleScriptProjectDictionaryService::class.java)
            .clearCachedDictionariesForTests()

        val registryService = AppleScriptSystemDictionaryRegistryService.getInstance()
        PlatformTestUtil.waitWithEventsDispatching(
            "Application dictionaries were not indexed",
            { registryService.areAppDictionariesIndexed() },
            10,
        )
    }

    private fun checkMailScript(stem: String) {
        val directory = File(testDataPath, getMyTargetDirectoryPath())
        installMailDictionaries(directory)
        val script = File(directory, "$stem.scpt")
        val psi = myFixture.configureByText("mail_$stem.scpt", script.readText())
        ParsingTestCase.doCheckResult(directory.path, psi, checkAllPsiRoots(), stem, false, true)
    }

    private fun installMailDictionaries(directory: File) {
        val scope = TestScope()
        Disposer.register(testRootDisposable) { scope.cancel() }
        val index = SdefIndexService(scope)
        ApplicationManager.getApplication().replaceService(SdefIndexService::class.java, index, testRootDisposable)
        val dictionaries = AppleScriptProjectDictionaryService(project)
        project.replaceService(AppleScriptProjectDictionaryService::class.java, dictionaries, testRootDisposable)

        // The parser reads terms from the index and command parameters from cached project dictionaries.
        fun loadDictionary(
            library: String,
            file: File,
        ) {
            assertTrue("Failed to index $file", index.parseDictionaryFile(file, library))
            val dictionary = buildTestDictionary(project, file.readText(), library, file.name)
            dictionaries.cacheDictionaryForTests(library, dictionary)
        }

        val resources = File("src/main/resources")
        loadDictionary(
            ApplicationDictionary.COCOA_STANDARD_LIBRARY,
            File(resources, ApplicationDictionary.COCOA_STANDARD_FILE),
        )
        loadDictionary(
            ApplicationDictionary.SCRIPTING_ADDITIONS_LIBRARY,
            File(resources, ApplicationDictionary.STANDARD_ADDITIONS_FILE),
        )
        loadDictionary("Mail", File(directory, "Mail.sdef"))
    }

    fun testWrongDictionary() = doParseScriptInPackageTest("wrong_dictionary")

    fun testClsVsProperty() = checkMailScript("class_vs_property")

    fun testClsVsDic() = checkMailScript("cls_vs_dic")

    fun testCoreServices() = doParseScriptInPackageTest("CoreServices")

    fun testDictionaryCommands() = doParseScriptInPackageTest("dictionary_commands")
}
