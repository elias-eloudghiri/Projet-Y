package com.example.back.story.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CharacterResolverTest {

    private final CharacterResolver resolver =
            new CharacterResolver(List.of("Narrateur", "Alice", "Luminès", "MONODOM", "???"));

    @Test
    void normalization() {
        assertThat(CharacterResolver.normalize("  Alice  :  ")).isEqualTo("Alice");
        assertThat(CharacterResolver.normalize("Alice\u00A0:")).isEqualTo("Alice");
        assertThat(CharacterResolver.normalize("Yann   et  Rouge")).isEqualTo("Yann et Rouge");
        assertThat(resolver.isDeclared("monodom ")).isTrue();
        assertThat(resolver.isDeclared("Monodome")).isFalse();
        assertThat(resolver.isDeclared("")).isFalse();
    }

    @Test
    void suggestionsAreCloseNamesOnly() {
        assertThat(resolver.suggestion("Lumines")).contains("Luminès");
        assertThat(resolver.suggestion("Monodome")).contains("MONODOM");
        assertThat(resolver.suggestion("Zorglub")).isEmpty();
    }

    @Test
    void unknownHiddenIdentity() {
        CharacterResolver.Resolution resolution = resolver.resolve("??? (Spade)");

        assertThat(resolution.resolved()).isFalse();
        assertThat(resolution.unknown()).containsOnlyKeys("Spade");
    }

    @Test
    void candidatesForThePreFilledForm() {
        Set<String> alone = Set.of("yann", "rouge");
        assertThat(CharacterResolver.candidates("Yann et Rouge", alone))
                .containsExactly("Yann", "Rouge");
        // Never written alone: a single character whose name contains « et ».
        assertThat(CharacterResolver.candidates("Bonnie et Clyde", alone))
                .containsExactly("Bonnie et Clyde");
        assertThat(CharacterResolver.candidates("Tout le monde", alone)).isEmpty();
        assertThat(CharacterResolver.candidates("Tout le monde sauf Mike et Yann", alone))
                .containsExactly("Mike", "Yann");
        assertThat(CharacterResolver.candidates("??? (Spade)", alone)).containsExactly("Spade");
        assertThat(CharacterResolver.candidates("Alice :", alone)).containsExactly("Alice");
    }
}
