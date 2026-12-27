package io.github.nikhil914.pdfapp.desktop

fun say(s: String) { System.err.println(s); System.err.flush() }

fun main(args: Array<String>) {
    val test = OnnxNativeRuntimeTest()
    for (name in args) {
        say("START $name")
        if (name == "bad") test.explainsWhatIsWrongWithAModel() else test.readsAScan()
        say("DONE $name")
    }
}
