package com.group7.minihouse.shared.entity;

import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;

/** Chữ ký của một bên trên phiên bản hợp đồng hoặc phụ lục. */
@Entity
@Table(name = "contract_signatures", uniqueConstraints = @UniqueConstraint(
        name = "UQ_contract_signatures_contract_version_addendum_party",
        columnNames = {"contract_id", "version_no", "addendum_id", "party"}))
public class ContractSignature {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "signature_id")
    private Integer signatureId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "contract_id", nullable = false)
    private RentalContract contract;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(name = "addendum_id")
    private Integer addendumId;

    @Column(name = "party", nullable = false, length = 10)
    private String party;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signer_user_id")
    private User signerUser;

    @Column(name = "signed_at", nullable = false)
    private LocalDateTime signedAt;

    @Column(name = "ip", length = 45)
    private String ip;

    @Nationalized
    @Column(name = "signature_url", length = 500)
    private String signatureUrl;

    @Column(name = "method", nullable = false, length = 10)
    private String method;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "witness_user_id")
    private User witnessUser;

    public ContractSignature() {}

    public Integer getSignatureId() { return signatureId; }
    public void setSignatureId(Integer signatureId) { this.signatureId = signatureId; }
    public RentalContract getContract() { return contract; }
    public void setContract(RentalContract contract) { this.contract = contract; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public Integer getAddendumId() { return addendumId; }
    public void setAddendumId(Integer addendumId) { this.addendumId = addendumId; }
    public String getParty() { return party; }
    public void setParty(String party) { this.party = party; }
    public User getSignerUser() { return signerUser; }
    public void setSignerUser(User signerUser) { this.signerUser = signerUser; }
    public LocalDateTime getSignedAt() { return signedAt; }
    public void setSignedAt(LocalDateTime signedAt) { this.signedAt = signedAt; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public String getSignatureUrl() { return signatureUrl; }
    public void setSignatureUrl(String signatureUrl) { this.signatureUrl = signatureUrl; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public User getWitnessUser() { return witnessUser; }
    public void setWitnessUser(User witnessUser) { this.witnessUser = witnessUser; }
}
