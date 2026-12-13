package pl.michalbzowski.windband.application.command.member;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDate;

@Data
public class CreateMemberCommand {
    @NotBlank(message = "Imię jest wymagane")
    private String firstName;

    @NotBlank(message = "Nazwisko jest wymagane")
    private String lastName;
    private LocalDate dateOfBirth;
    private LocalDate joinedDate;
    private String email;
    private String phone;
    private Long instrumentId;
    private boolean emailConsentGiven;
}
