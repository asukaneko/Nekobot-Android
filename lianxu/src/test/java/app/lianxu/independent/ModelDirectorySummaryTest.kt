package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelDirectorySummaryTest {
    private val config=ModelConfig("example","示例服务","custom","https://example.invalid","demo")

    @Test fun selectedConfigurationShowsSavedName(){
        assertEquals(config.name,modelDirectorySummary(true,false,listOf(config),config.id))
    }

    @Test fun savedConfigurationWithoutDefaultShowsUnselected(){
        assertEquals("未选择",modelDirectorySummary(true,false,listOf(config),""))
    }

    @Test fun onlySuccessfulEmptyReadShowsUnconfigured(){
        assertEquals("",modelDirectorySummary(false,false,emptyList(),""))
        assertEquals("未配置",modelDirectorySummary(true,false,emptyList(),""))
        assertEquals("请查看",modelDirectorySummary(false,true,emptyList(),""))
        assertEquals("请查看",modelDirectorySummary(true,true,listOf(config),config.id))
    }
}
