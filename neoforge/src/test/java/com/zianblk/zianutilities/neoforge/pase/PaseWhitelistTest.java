package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.CommandList;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaseWhitelistTest {
  @Test void theListIsWrittenAndReadBackInTheSameOrder() {
    List<String> list = List.of("give {player} minecraft:diamond 5", "xp add {player} 5 levels", "lp user {player} permission set zian.vip true");
    String text = PaseRewardJson.whitelistToJson(list);
    assertEquals(list, PaseRewardJson.parseWhitelistList(text));
    assertEquals(Set.copyOf(list), PaseRewardJson.parseWhitelist(text));
    assertEquals(1, JsonParser.parseString(text).getAsJsonObject().get("formatVersion").getAsInt());
  }

  @Test void anEmptyListAndTheDefaultFileAreTheSame() {
    assertEquals(PaseRewardJson.parseWhitelistList(PaseRewardJson.whitelistDefaultJson()), PaseRewardJson.parseWhitelistList(PaseRewardJson.whitelistToJson(List.of())));
  }

  @Test void everyTextOfTheListRulesIsInTheLanguageFiles() throws Exception {
    for (String name : new String[] {"es_es.json", "es_mx.json", "en_us.json"}) {
      var json = JsonParser.parseString(new String(PaseWhitelistTest.class.getResourceAsStream("/assets/zianutilities/lang/" + name).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
      for (String[] t : CommandList.TEXTS) {
        assertTrue(json.has(t[0]), name + " " + t[0]);
        if (name.startsWith("es_")) assertEquals(t[1], json.get(t[0]).getAsString());
      }
    }
  }

  private static final class Set {
    static java.util.Set<String> copyOf(List<String> l) { return java.util.Set.copyOf(l); }
  }
}
