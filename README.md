# Chat with your college notes

A Java app that answers questions from PDF notes using retrieval-augmented generation.

## How it works
PDFBox extracts the text, nomic-embed-text finds the closest chunks, and Llama 3.2 answers from them.

## Run
Needs JDK 17+, Maven and Ollama.

    ollama pull llama3.2
    ollama pull nomic-embed-text
    mvn compile org.codehaus.mojo:exec-maven-plugin:3.5.0:java -Dexec.mainClass=NotesChat -Dexec.args="notes.pdf"
