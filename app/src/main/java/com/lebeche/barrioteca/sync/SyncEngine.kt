package com.lebeche.barrioteca.sync

import android.content.Context
import com.lebeche.barrioteca.data.Member
import com.lebeche.barrioteca.data.Prefs
import com.lebeche.barrioteca.data.SlmsApi
import com.lebeche.barrioteca.data.parseLoans
import com.lebeche.barrioteca.notif.Notifications
import kotlinx.coroutines.CancellationException

/**
 * Compara el estado de SLiMS con la última instantánea guardada y notifica
 * los cambios relacionados con la socia conectada:
 *  - caducidad de la membresía,
 *  - préstamos nuevos y devoluciones,
 *  - préstamos próximos a vencer,
 *  - libros nuevos añadidos al catálogo.
 */
object SyncEngine {

    /**
     * Ejecuta la sincronización completa. Devuelve `true` si las consultas
     * principales se completaron correctamente o `false` si hubo algún fallo de red.
     */
    suspend fun sync(context: Context): Boolean {
        val member = Prefs.member(context) ?: return false

        val memberOk = runStep { syncMembership(context, member) }
        val loansOk = runStep { syncLoans(context, member.id) }
        val catalogOk = runStep { syncCatalog(context) }
        return memberOk && loansOk && catalogOk
    }

    private suspend fun runStep(block: suspend () -> Boolean): Boolean {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun syncMembership(context: Context, old: Member): Boolean {
        val res = SlmsApi.verifyMember(old.id)
        if (!res.success || res.data == null) return false

        val name = res.data.optString("member_name", old.name)
        val expire = if (res.data.isNull("expire_date")) null else res.data.optString("expire_date")
        val expired = res.data.optBoolean("is_expired", false)
        Prefs.saveMember(context, Member(old.id, name, expire, expired))

        if (expired) {
            val expiredKey = "expired_${expire ?: "unknown"}"
            if (!Prefs.notifiedMembership(context, expiredKey)) {
                Notifications.notify(
                    context,
                    "Membresía caducada",
                    "Tu carné de socia ha caducado. Pásate por la biblioteca para renovarlo.",
                    2001
                )
                Prefs.markNotifiedMembership(context, expiredKey)
            }
        } else if (expire != null) {
            val days = DateUtils.daysUntil(expire)
            if (days != null && days in 0..7 && !Prefs.notifiedMembership(context, expire)) {
                val msg = if (days == 0) "Tu carné de socia caduca hoy."
                else "Tu carné de socia caduca en $days día(s)."
                Notifications.notify(context, "Caducidad de socia", msg, 2001)
                Prefs.markNotifiedMembership(context, expire)
            }
        }
        return true
    }

    private suspend fun syncLoans(context: Context, memberId: String): Boolean {
        val res = SlmsApi.memberLoans(memberId)
        if (!res.success) return false

        val loans = parseLoans(res.list)
        val hadSnapshot = Prefs.hasLoansSnapshot(context)
        if (hadSnapshot) {
            val previous = Prefs.loansSnapshot(context)
            val prevIds = previous.map { it.loanId }.toSet()
            val currIds = loans.map { it.loanId }.toSet()

            // Préstamos nuevos
            for (l in loans.filter { it.loanId !in prevIds }) {
                Notifications.notify(
                    context,
                    "Nuevo préstamo",
                    "${l.title} — vence el ${DateUtils.formatDate(l.dueDate)}.",
                    idFor(l.loanId)
                )
            }

            // Devoluciones (ya no están en el listado)
            for (l in previous.filter { it.loanId !in currIds }) {
                Notifications.notify(context, "Libro devuelto", l.title, idFor(l.loanId))
            }
        }

        // Préstamos próximos a vencer (una sola vez por préstamo y fecha)
        for (l in loans) {
            val days = DateUtils.daysUntil(l.dueDate) ?: continue
            if (days in -2..2) {
                if (Prefs.notifiedDue(context, l.loanId) != l.dueDate) {
                    val msg = when {
                        days < 0 -> "${l.title} — préstamo vencido."
                        days == 0 -> "${l.title} — vence hoy."
                        else -> "${l.title} — vence en $days día(s)."
                    }
                    Notifications.notify(context, "Préstamo próximo a vencer", msg, idFor(l.loanId))
                    Prefs.markNotifiedDue(context, l.loanId, l.dueDate)
                }
            }
        }

        Prefs.saveLoansSnapshot(context, loans)
        return true
    }

    private suspend fun syncCatalog(context: Context): Boolean {
        val res = SlmsApi.catalogList()
        if (!res.success || res.list == null) return false

        val ids = linkedSetOf<String>()
        for (i in 0 until res.list.length()) {
            val id = res.list.optJSONObject(i)?.optString("id").orEmpty()
            if (id.isNotEmpty()) ids.add(id)
        }

        val previous = Prefs.catalogIds(context)
        val added = ids - previous
        if (previous.isNotEmpty() && added.isNotEmpty()) {
            val msg = if (added.size == 1) "Se ha añadido 1 libro nuevo."
            else "Se han añadido ${added.size} libros nuevos."
            Notifications.notify(context, "Novedades en la biblioteca", msg, 2002)
        }
        Prefs.saveCatalogIds(context, ids)
        return true
    }

    private fun idFor(loanId: String): Int = (loanId.hashCode() and 0x7fffff) + 3000
}
