package pl.well_eater.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "foods")
public class FoodEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", unique = true, nullable = false)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private FoodCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private FoodType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit", nullable = false)
    private UnitType unit;

    /** The name of an account, so it must not leave the server. */
    @JsonIgnore
    @Column(name = "added_by")
    private String addedBy;

    @OneToOne(cascade = CascadeType.ALL)
    @JoinColumn(name = "macronutrients_id", nullable = false, updatable = false)
    private MacroEntity macros;

    @JsonIgnore
    @Column(name = "to_delete", nullable = false)
    private boolean toDelete;

    /** Hidden from lists and new meals, but kept because saved meals use it. */
    @Column(name = "archived", nullable = false)
    private boolean archived;
}
