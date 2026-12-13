package com.island.phone.data.repo

import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.wallet.WalletKind
import com.island.phone.data.db.wallet.WalletOwner

enum class TransferFail { NO_PERSONA, NOT_ENOUGH, FAILED }

class TransferSend(val message: MessageEntity?, val fail: TransferFail?)

// 聊天里的转账（P9-1e、P9-1f）：转账消息和「我的钱包」一起动。
// 钱包是正在使用的那个人设的；角色那边的钱包不跟着记账
class ChatTransferRepository(
    private val messages: ChatMessageRepository,
    private val wallet: WalletRepository,
) {
    // 正在使用的人设的钱包；一个人设都没有返回空
    suspend fun myOwner(): WalletOwner? {
        val all = wallet.personas()
        val persona = all.firstOrNull { it.isCurrent } ?: all.firstOrNull() ?: return null
        return WalletOwner(WalletOwner.PERSONA, persona.id)
    }

    suspend fun balance(owner: WalletOwner): Long = wallet.account(owner).balanceCents

    suspend fun hasPassword(owner: WalletOwner): Boolean = wallet.account(owner).payHash.isNotEmpty()

    // 我发一笔转账：余额不够不发；发出去后从我的钱包里记一笔支出
    suspend fun send(conversationId: Long, cents: Long, note: String, peerName: String): TransferSend {
        val owner = myOwner() ?: return TransferSend(null, TransferFail.NO_PERSONA)
        if (balance(owner) < cents) return TransferSend(null, TransferFail.NOT_ENOUGH)
        val sent = messages.sendTransfer(conversationId, cents, note)
            ?: return TransferSend(null, TransferFail.FAILED)
        wallet.addFlow(owner, -cents, WalletKind.TRANSFER, peerName, note)
        return TransferSend(sent, null)
    }

    // 收下角色发来的转账：状态改成已收款，钱记进我的钱包。已经处理过的返回空
    suspend fun accept(message: MessageEntity, peerName: String): MessageEntity? {
        if (message.senderType != SenderType.CHAR) return null
        val content = TransferContent.parse(message.content) ?: return null
        val updated = messages.settleTransfer(message.id, TransferStatus.RECEIVED) ?: return null
        val owner = myOwner()
        if (owner != null) wallet.addFlow(owner, content.cents, WalletKind.TRANSFER, peerName, content.note)
        return updated
    }

    // 退回角色发来的转账：只改状态，钱包不动
    suspend fun giveBack(message: MessageEntity): MessageEntity? {
        if (message.senderType != SenderType.CHAR) return null
        return messages.settleTransfer(message.id, TransferStatus.RETURNED)
    }

    // 角色处理了我最近一笔还没处理的转账：收下只改状态；退回时钱回到我的钱包
    suspend fun settleMine(conversationId: Long, accept: Boolean, peerName: String): Boolean {
        val pending = messages.latestPendingTransfer(conversationId, SenderType.USER) ?: return false
        val content = TransferContent.parse(pending.content) ?: return false
        val status = if (accept) TransferStatus.RECEIVED else TransferStatus.RETURNED
        messages.settleTransfer(pending.id, status) ?: return false
        if (!accept) {
            val owner = myOwner()
            if (owner != null) wallet.addFlow(owner, content.cents, WalletKind.TRANSFER, peerName, "已退回")
        }
        return true
    }
}
