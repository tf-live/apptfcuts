package br.com.tfeventos.vmixcut.core

/**
 * Agenda e cancela tarefas para daqui a pouco. No Android é o Handler da thread principal
 * (veja HandlerScheduler); nos testes é um relógio manual.
 */
interface Scheduler {
    fun postDelayed(task: Runnable, delayMs: Long)
    fun cancel(task: Runnable)
}

/**
 * Guarda os fluxos de vídeo que estão vivos (um por chave [K]) e os reaproveita quando a tela é refeita.
 *
 * Por quê: ao girar o aparelho o Compose joga fora os quadros do Preview/PGM e monta outros. Se cada quadro novo
 * abrisse uma conexão nova (SRT ou OMT), o vídeo cairia a cada giro: o vMix ainda não largou a conexão velha, o
 * decodificador é recriado, o app trava um pouco e aparece "sem sinal". Com o hub, quem sai só "devolve" o fluxo
 * ([release]); ele continua rodando por mais [graceMs] e quem chegar logo depois ([acquire]) pega o mesmo fluxo,
 * sem reconectar. Se ninguém voltar nesse tempo, o fluxo é encerrado ([destroy]).
 *
 * Só a thread principal mexe aqui (não tem trava de propósito).
 */
class StreamHub<K : Any, S : Any>(
    private val graceMs: Long,
    private val scheduler: Scheduler,
    private val destroy: (K, S) -> Unit,
) {
    private class Entry<S>(val stream: S) {
        var refs = 0
        var killTask: Runnable? = null
    }

    private val map = HashMap<K, Entry<S>>()

    /** Pega o fluxo de [key]; se não existir, cria com [create]. Cancela o encerramento que estava marcado. */
    fun acquire(key: K, create: () -> S): S {
        var e = map[key]
        if (e == null) {
            e = Entry(create())
            map[key] = e
        }
        val pending = e.killTask
        if (pending != null) {
            scheduler.cancel(pending)
            e.killTask = null
        }
        e.refs++
        return e.stream
    }

    /** Devolve o fluxo de [key]. Quando ninguém mais usa, ele é encerrado depois de [graceMs]. */
    fun release(key: K) {
        val e = map[key] ?: return
        if (e.refs > 0) e.refs--
        if (e.refs > 0 || e.killTask != null) return
        val task = object : Runnable {
            override fun run() {
                if (e.killTask !== this) return
                e.killTask = null
                if (e.refs == 0 && map[key] === e) {
                    map.remove(key)
                    try {
                        destroy(key, e.stream)
                    } catch (_: Throwable) {
                        // encerrar nunca pode derrubar quem chamou
                    }
                }
            }
        }
        e.killTask = task
        scheduler.postDelayed(task, graceMs)
    }

    /** Já existe um fluxo vivo para [key] (em uso ou esperando o fim da carência)? */
    fun contains(key: K): Boolean = map.containsKey(key)

    /** Quantos usam o fluxo de [key] agora. */
    fun refs(key: K): Int = map[key]?.refs ?: 0

    /** Quantos fluxos estão vivos. */
    fun size(): Int = map.size
}
