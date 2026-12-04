package com.shouryuuko.aizo.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "request_log")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class RequestLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @Column(name = "ip", length = 45)
    private String ip;

    @Column(name = "ip2", length = 45)
    private String ip2;

    @Column(name = "empty")
    private Boolean empty;

    @Column(name = "name", length = 255)
    private String name;

    @Column(name = "date")
    private LocalDateTime date;

    @Column(name = "method", length = 10)
    private String method;

    @Column(name = "path", length = 1000)
    private String path;

    @Column(name = "params", length = 4000)
    private String params;

    @Column(name = "version", length = 20)
    private String version;

    @Column(name = "response", length = 8000)
    private String response;

    @Column(name = "size")
    private Long size;
}
