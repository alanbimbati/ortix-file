package it.ortix.file.scanner

import it.ortix.file.CopiaSicura
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Scrive i documenti senza che Syncthing ne veda mai uno a metà e senza sovrascrivere niente.
 *
 * 1. Tutto viene scritto in temporanei che Syncthing ignora.
 * 2. I nomi definitivi si prenotano con una creazione esclusiva: se nel frattempo un altro ha
 *    creato quel file, la prenotazione fallisce e si passa al numero dopo.
 * 3. Ogni temporaneo prende il posto della propria prenotazione vuota.
 *
 * Ogni fase è annotata prima di cominciare, così [riprendi] sa che cosa finire o togliere.
 */
object Salvataggio {
    fun salva(
        directory: File,
        name: String,
        format: Formato,
        pages: Int,
        annota: (SalvataggioInCorso) -> Unit,
        scrivi: (index: Int, out: OutputStream) -> Unit
    ): List<File> {
        val count = NomeScansione.file(name, format, pages, 1).size
        val temporary = List(count) { File(directory, CopiaSicura.temporaryName()) }
        val reserved = mutableListOf<File>()
        try {
            var note = SalvataggioInCorso(temporary.map { it.path })
            annota(note)
            temporary.forEachIndexed { index, file ->
                FileOutputStream(file).use { stream ->
                    val buffered = stream.buffered(1 shl 16)
                    scrivi(index, buffered)
                    buffered.flush()
                    stream.fd.sync()
                }
            }
            note = note.copy(byte = temporary.map { it.length() })
            var attempt = 1
            while (reserved.isEmpty()) {
                val (number, names) = NomeScansione.liberi(directory, name, format, pages, attempt)
                val targets = names.map { File(directory, it) }
                annota(note.copy(definitivi = targets.map { it.path }))
                for (target in targets) {
                    if (target.createNewFile()) {
                        reserved += target
                    } else {
                        reserved.forEach { it.delete() }
                        reserved.clear()
                        break
                    }
                }
                attempt = number + 1
            }
            temporary.zip(reserved).forEach { (from, to) -> sostituisci(from, to) }
            return reserved
        } catch (e: Throwable) {
            // Tutto ciò che c'è in questi elenchi l'abbiamo creato noi, adesso.
            temporary.forEach { it.delete() }
            reserved.forEach { it.delete() }
            throw e
        }
    }

    /**
     * Dopo un'interruzione. Se i temporanei erano completi finisce il lavoro e restituisce i file;
     * altrimenti li toglie e restituisce un elenco vuoto: le pagine sono ancora nella scansione.
     */
    fun riprendi(note: SalvataggioInCorso): List<File> {
        val temporary = note.temporanei.map { File(it) }
        val targets = note.definitivi.map { File(it) }
        val complete = targets.isNotEmpty() && targets.indices.all { index ->
            val size = note.byte[index]
            if (temporary[index].exists()) {
                temporary[index].length() == size && targets[index].length() == 0L
            } else {
                targets[index].length() == size
            }
        }
        if (complete) {
            try {
                targets.forEachIndexed { index, target ->
                    if (temporary[index].exists()) sostituisci(temporary[index], target)
                }
                return targets
            } catch (e: IOException) {
                // Si torna alle pagine, più sotto.
            }
        }
        temporary.forEach { it.delete() }
        targets.filter { it.exists() && it.length() == 0L }.forEach { it.delete() }
        return emptyList()
    }

    private fun sostituisci(temporary: File, target: File) {
        if (!temporary.renameTo(target)) throw IOException("Nome definitivo non assegnato: ${target.name}")
    }
}
