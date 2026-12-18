package xyz.etworks.studio.core;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class StudioAiAgentTest {
    @Test void offlineGenerationCarriesContextsAndUndoableApply(){
        var agent=new StudioAiAgent();var proposal=agent.propose("create @file scripts/demo.rbis @scene village behavior", "old", 1);
        assertTrue(proposal.after().contains("behavior"));assertTrue(proposal.contextTags().contains("@file"));assertTrue(proposal.contextTags().contains("@scene"));
        PieceTableBuffer buffer=new PieceTableBuffer("old");proposal.apply(buffer,0,3);assertEquals(proposal.after(),buffer.getText());assertTrue(buffer.undo());assertEquals("old",buffer.getText());
    }
    @Test void environmentProviderDetectionDoesNotRequireSecrets(){
        assertEquals(StudioAiAgent.Provider.OFFLINE,StudioAiAgent.Configuration.fromEnvironment(java.util.Map.of()).provider());
        assertEquals(StudioAiAgent.Provider.OLLAMA,StudioAiAgent.Configuration.fromEnvironment(java.util.Map.of("OLLAMA_BASE_URL","http://localhost:11434")).provider());
    }
}
