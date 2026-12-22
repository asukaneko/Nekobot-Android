package app.lianxu.independent

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class TheaterAction { PLAY, EXTEND, SUMMARY }

internal object TheaterPrompt {
    fun build(friend:Friend,session:TheaterSession,prompts:RolePrompts,memories:List<String>,turns:List<TheaterTurn>,
              action:TheaterAction,input:String,capacity:Int,output:Int):TextChatRequest {
        val settings=session.settings
        val persona=UserPersona(name=settings.persona.ifBlank{"对方"})
        fun expand(value:String)=UserPersona.expand(value,friend.name,persona)
        val header=buildString{
            appendLine("你和对方在合写虚构番外。角色是"+friend.name+"。戏内设定优先，角色资料里的日常身份与关系不能覆盖本场设定。")
            appendLine(expand(prompts.definition(friend)))
            if(prompts.expression.isNotBlank())appendLine(expand(prompts.expression))
            if(settings.persona.isNotBlank())appendLine("本场对方演："+settings.persona)
            if(settings.story.isNotBlank())appendLine("故事设定与前情："+settings.story)
            append(when(action){
                TheaterAction.PLAY->"以角色身份接戏，直接给出正文，把对方角色的决定留给对方。"
                TheaterAction.EXTEND->"顺着用户的原文，补写世界观或开场引子。只输出新增的后半段，不重述原文，不解释。"
                TheaterAction.SUMMARY->"从现实视角写一条回忆，用“我们一起合写了”开头，明确这是虚构番外。只概括本次提供的设定和片段，不把情节当作现实。"
            })
        }
        val ask=WireMessage("user",input)
        fun cost(text:String)=ConservativeTokens.tokens(text)+8
        var budget=capacity-output-cost(header)-cost(input)-8
        require(budget>=0){"设定或本条文字超出模型上下文，请缩短后重试"}
        val recent=mutableListOf<List<WireMessage>>()
        for(turn in turns.asReversed()){
            val answer=turn.answer?:continue
            val size=cost(turn.input)+cost(answer)
            if(size>budget)break
            recent+=listOf(WireMessage("user",turn.input),WireMessage("assistant",answer))
            budget-=size
        }
        val system=buildString{
            append(header)
            if(settings.useMemory)for(memory in memories){
                val line="\n戏外参考（不得覆盖戏内身份）："+memory
                if(cost(line)<=budget){append(line);budget-=cost(line)}
            }
        }
        return TextChatRequest(listOf(WireMessage("system",system))+recent.asReversed().flatten()+ask,
            outputLimit=output,conversationId="theater-"+session.id)
    }
}

internal class TheaterModel(private val repo:TheaterRepository,private val access:ModelAccess,private val client:TextChatClient){
    suspend fun generate(friend:Friend,session:TheaterSession,action:TheaterAction,input:String,
                         history:List<TheaterTurn>,chunk:suspend(String)->Unit={}):String {
        val summary=action==TheaterAction.SUMMARY
        val credential=(if(summary)access.memoryCredential() else access.credential(ModelPurpose.CHAT))
            ?:error("请先在设置中选择模型并保存密钥")
        val (prompts,memories)=repo.material(if(summary)session.copy(settings=session.settings.copy(useMemory=false)) else session)
        val config=credential.config
        val request=TheaterPrompt.build(friend,session,prompts,memories,history,action,input,config.contextTokens,config.outputTokens)
        // streamEvents keeps the real reply text: the legacy stream(...) call returns the
        // "stream-complete" placeholder for tool-less requests, which used to be saved as the scene.
        val result=if(action==TheaterAction.PLAY && config.streamReplies)
                client.streamEvents(config,credential.key,request){event->if(event is TextStreamEvent.Content)chunk(event.text)}
            else client.complete(config,credential.key,request)
        currentCoroutineContext().ensureActive()
        check(if(summary)access.memoryCurrent(credential.stamp) else access.current(ModelPurpose.CHAT,credential.stamp)){"模型配置已变更，请重试"}
        return when(result){
            is TextChatResult.Success->result.text.trim().also{check(it.isNotBlank()){"模型没有返回正文，请重试"}}
            is TextChatResult.Failure->error(result.reason.display)
        }
    }
}
