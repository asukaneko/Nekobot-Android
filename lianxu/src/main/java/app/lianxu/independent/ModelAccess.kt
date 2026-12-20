package app.lianxu.independent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ModelCredential(val config:ModelConfig,val key:String,val stamp:String) {override fun toString()="ModelCredential(redacted)"}
class ModelAccess(private val vault:ModelVault){
    internal val statusNamespace get()=vault.statusNamespace
    private fun storedCredential(purpose:ModelPurpose):ModelCredential? {
        val id=vault.purposeId(purpose);val config=vault.list().firstOrNull{it.id==id}?:return null
        val key=vault.secret(id);if(key.isBlank())return null
        return ModelCredential(config,key,vault.selectionStamp(purpose))
    }
    suspend fun credential(purpose:ModelPurpose)=readSelectedCredential({purpose},::storedCredential)
    /** Explicit memory selection wins. Only an unset memory purpose falls back to chat. */
    suspend fun memoryCredential():ModelCredential? = credential(if(vault.purposeId(ModelPurpose.MEMORY).isBlank())ModelPurpose.CHAT else ModelPurpose.MEMORY)
    fun memoryCurrent(stamp:String)=current(if(vault.purposeId(ModelPurpose.MEMORY).isBlank())ModelPurpose.CHAT else ModelPurpose.MEMORY,stamp)
    private fun researchPurpose() = if (vault.purposeId(ModelPurpose.RESEARCH).isEmpty()) ModelPurpose.CHAT else ModelPurpose.RESEARCH
    private fun researchStamp(purpose:ModelPurpose,stamp:String)=listOf(
        purpose.key, vault.purposeRevision(ModelPurpose.RESEARCH), stamp, vault.selectionStamp(ModelPurpose.CHAT)
    ).joinToString(":")
    suspend fun researchCredential() = readSelectedCredential(::researchPurpose) { purpose ->
        storedCredential(purpose)?.let { ModelCredential(it.config, it.key, researchStamp(purpose,it.stamp)) }
    }
    fun researchCurrent(stamp: String) = AppMutationGate.read {
        val purpose = researchPurpose()
        val selected = vault.selectionStamp(purpose)
        selected.isNotEmpty() && stamp == researchStamp(purpose,selected)
    }
    private fun reviewPurpose()=reviewPurposeFor(vault.purposeId(ModelPurpose.REVIEW),vault.purposeId(ModelPurpose.MEMORY))
    private fun reviewStamp(purpose:ModelPurpose,selected:String)=listOf(purpose.key,selected,
        vault.purposeRevision(ModelPurpose.REVIEW),if(purpose==ModelPurpose.CHAT)vault.purposeRevision(ModelPurpose.MEMORY) else "").joinToString(":")
    suspend fun effectiveReviewTarget()=withContext(Dispatchers.IO){AppMutationGate.read{
        val purpose=reviewPurpose()
        val config=vault.list().find{it.id==vault.purposeId(purpose)}
        val origin=when(purpose){ModelPurpose.REVIEW->"独立回顾";ModelPurpose.MEMORY->"沿用记忆模型";else->"沿用聊天模型"}
        if(config==null) "$origin · 未配置" else "$origin · ${config.name}（${config.modelId}）"
    }}
    suspend fun reviewCredential()=readSelectedCredential(::reviewPurpose){purpose->
        storedCredential(purpose)?.let{ModelCredential(it.config,it.key,reviewStamp(purpose,it.stamp))}
    }
    fun reviewCurrent(stamp:String):Boolean=AppMutationGate.read {
        val purpose=reviewPurpose()
        val selected=vault.selectionStamp(purpose)
        selected.isNotEmpty() && stamp==reviewStamp(purpose,selected)
    }
    fun current(purpose:ModelPurpose,stamp:String)=stamp.isNotEmpty()&&vault.selectionStamp(purpose)==stamp
}
internal fun reviewPurposeFor(reviewId:String?,memoryId:String?)=when{
    !reviewId.isNullOrBlank()->ModelPurpose.REVIEW
    !memoryId.isNullOrBlank()->ModelPurpose.MEMORY
    else->ModelPurpose.CHAT
}

internal suspend fun readSelectedCredential(select:()->ModelPurpose,read:(ModelPurpose)->ModelCredential?):ModelCredential? =
    withContext(Dispatchers.IO){AppMutationGate.read{read(select())}}
