package com.simbest.cloud.cores.sys.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.simbest.cloud.cores.annotations.EntityIdPrefix;
import com.simbest.cloud.cores.base.model.GenericModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.GenericGenerator;

/** RSA key pair assigned to one application code. */
@Entity
@Table(name = "app_rsa_key_config", uniqueConstraints = @UniqueConstraint(
        name = "uk_app_rsa_key_config_appcode", columnNames = "appcode"))
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class AppRsaKeyConfig extends GenericModel {

    @Id
    @Column(name = "id", length = 40)
    @GeneratedValue(generator = "snowFlakeId")
    @GenericGenerator(name = "snowFlakeId", strategy = "com.simbest.boot.util.distribution.id.SnowflakeId")
    @EntityIdPrefix(prefix = "RK")
    private String id;

    @Column(nullable = false, length = 100)
    private String appcode;

    @Column(name = "public_key", nullable = false, length = 2000)
    private String publicKey;

    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @Column(name = "private_key", nullable = false, length = 3000)
    private String privateKey;
}
