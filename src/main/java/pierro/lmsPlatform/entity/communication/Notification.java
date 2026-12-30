package pierro.lmsPlatform.entity.communication;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "Notifications")
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true,nullable = false,columnDefinition = "NVARCHAR(255)")
    private String title;
    @Column(nullable = false,columnDefinition = "NVARCHAR(MAX)")
    private String description;
}
