package vadl

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

open class GenerateCocoParserTask @Inject constructor(
    private val execOps: ExecOperations,
) : DefaultTask() {
    @InputFiles
    val inputFiles: ConfigurableFileCollection = project.files()

    @InputFile
    val cocoJar = project.objects.fileProperty()

    @Input
    val failOnWarnings = project.objects.property(Boolean::class.java).convention(false)

    @OutputDirectory
    val outputDir = project.objects.directoryProperty().convention(
        project.layout.buildDirectory.dir("generated/sources/coco/java/main"),
    )

    @TaskAction
    fun generate() {
        val outputDirFile = outputDir.get().asFile
        if (!outputDirFile.exists()) {
            outputDirFile.mkdirs()
        }

        inputFiles.files.forEach { inputFile ->
            println("Generating from $inputFile...")
            val stdout = ByteArrayOutputStream()
            val result = execOps.exec {
                standardOutput = stdout
                isIgnoreExitValue = true
                commandLine(
                    "java",
                    "-jar",
                    cocoJar.get().asFile.absolutePath,
                    "-o",
                    outputDirFile.path,
                    inputFile,
                )
            }
            val output = stdout.toString(Charsets.UTF_8)
            print(output)
            result.assertNormalExitValue()
            if (failOnWarnings.get()) {
                checkCocoWarnings(inputFile, output)
            }
            println("------")
        }
    }

    private fun checkCocoWarnings(inputFile: File, output: String) {
        val allowedNullableProductions = setOf(
            "vadl",
            "annotations",
            "commonDefinitionList",
            "isaDefinitionList",
            "assemblyParameterList",
            "statementList",
            "macroBody",
        )
        val unexpected = output.lineSequence()
            .map(String::trim)
            .filter { line ->
                // Coco/R also reports nullable and unreachable productions without a warning label.
                when {
                    line.endsWith(" deletable") ->
                        line.removeSuffix(" deletable") !in allowedNullableProductions
                    else -> "Warning:" in line || line.startsWith("LL1 warning in ") ||
                        line.endsWith(" cannot be reached")
                }
            }
            .toList()
        if (unexpected.isNotEmpty()) {
            throw GradleException(
                "Unexpected Coco/R diagnostics for $inputFile:\n${unexpected.joinToString("\n")}",
            )
        }
    }
}
