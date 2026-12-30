package pierro.lmsPlatform.entity.communication;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "Events")
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true,nullable = false,columnDefinition = "NVARCHAR(255)")
    private String title;
    @Column(nullable = false,columnDefinition = "NVARCHAR(MAX)")
    private String description;
    private LocalDate date;
    @OneToMany(mappedBy = "event", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<Member> members = new HashSet<>(

    );
}
