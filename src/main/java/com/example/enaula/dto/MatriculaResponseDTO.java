
package com.example.enaula.dto;

import com.example.enaula.entity.StatusMatricula;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record MatriculaResponseDTO(

        Long id,

        Long aulaId,

        String materia,

        Long alunoId,

        String nomeAluno,

        String emailAluno,

        StatusMatricula status,

        String motivoRecusa,

        LocalDateTime dataSolicitacao,

        LocalDateTime dataDecisao,

        // Dados complementares da aula
        String nomeProfessor,

        LocalDate dataAula,

        LocalTime horario,

        String modalidade,

        BigDecimal valorAula

) {}
