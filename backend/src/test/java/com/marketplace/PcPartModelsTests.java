package com.marketplace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.model.PcPartModels;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PcPartModelsTests {
    @Test
    void matchesPythonForNewComponentsAndRequiresObservedSpecPairs() throws Exception {
        var mapper = new ObjectMapper();
        var models = new PcPartModels(mapper);
        TypeReference<Map<String, JsonNode>> type = new TypeReference<>() {};
        var cpu = mapper.readValue("""
                {"brand":"AMD","microarchitecture":"Zen 4","core_count":8,"base_clock_ghz":4.2,"tdp_w":120}
                """, type);
        var board = mapper.readValue("""
                {"brand":"Asus","socket":"AM4","chipset":"B550","board_format":"Micro ATX",
                 "memory_slots":4,"max_memory_gb":128}
                """, type);
        var ssd = mapper.readValue("""
                {"brand":"Crucial","capacity_gb":2000,"drive_format":"M.2-2280","drive_interface":"M.2 PCIe 4.0 X4"}
                """, type);
        assertThat(models.catalogUsd("processors", cpu).orElseThrow()).isCloseTo(290.5144623575916, within(1e-8));
        var explanation = models.explain("processors", cpu).orElseThrow();
        assertThat(explanation.multipliers()).containsOnlyKeys(cpu.keySet());
        assertThat(explanation.multipliers().values().stream().reduce(explanation.baseUsd(), (a, b) -> a * b))
                .isCloseTo(explanation.usd(), within(1e-8));
        assertThat(models.catalogUsd("motherboards", board).orElseThrow()).isCloseTo(177.99717224593374, within(1e-8));
        assertThat(models.catalogUsd("ssds", ssd).orElseThrow()).isCloseTo(190.38402768099334, within(1e-8));
        cpu.put("brand", mapper.valueToTree("Intel"));
        board.put("socket", mapper.valueToTree("AM5"));
        ssd.put("drive_format", mapper.valueToTree("2.5"));
        assertThat(models.catalogUsd("processors", cpu)).isEmpty();
        assertThat(models.explain("processors", cpu)).isEmpty();
        assertThat(models.catalogUsd("motherboards", board)).isEmpty();
        assertThat(models.catalogUsd("ssds", ssd)).isEmpty();
    }

    @Test
    void matchesPythonBeforeCurrencyRoundingAndAbstainsOutsideTrainingRanges() throws Exception {
        var mapper = new ObjectMapper();
        var models = new PcPartModels(mapper);
        TypeReference<Map<String, JsonNode>> type = new TypeReference<>() {};
        var gpu = mapper.readValue("""
                {"brand":" sapphire ","gpu_model":"RX 9060 XT 16 GB"}
                """, type);
        var monitor = mapper.readValue("""
                {"brand":"KOORUI","screen_inches":24,"width_px":1920,"height_px":1080,
                 "refresh_hz":165,"panel_type":"IPS"}
                """, type);
        var ram = mapper.readValue("""
                {"brand":"G.Skill","ddr_type":"DDR5","speed_mts":6000,"modules":2,"module_gb":16}
                """, type);
        assertThat(models.catalogUsd("graphics-cards", gpu).orElseThrow()).isCloseTo(421.14924926872396, within(1e-8));
        assertThat(models.catalogUsd("monitors", monitor).orElseThrow()).isCloseTo(154.77623030118477, within(1e-8));
        assertThat(models.catalogUsd("ram", ram).orElseThrow()).isCloseTo(131.1728027815881, within(1e-8));
        monitor.put("refresh_hz", mapper.valueToTree(1000));
        assertThat(models.catalogUsd("monitors", monitor)).isEmpty();
        ram.put("ddr_type", mapper.valueToTree("DDR9"));
        assertThat(models.catalogUsd("ram", ram)).isEmpty();
    }
}
