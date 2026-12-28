using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace OpControl.Parental.Server.Data.Migrations
{
    /// <inheritdoc />
    public partial class Job52TvDailyLimit : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<bool>(
                name: "UsesOwnDailyLimit",
                table: "Devices",
                type: "boolean",
                nullable: false,
                defaultValue: false);

            migrationBuilder.CreateTable(
                name: "DeviceDailyLimits",
                columns: table => new
                {
                    DeviceId = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    Enabled = table.Column<bool>(type: "boolean", nullable: false),
                    MondayMinutes = table.Column<int>(type: "integer", nullable: false),
                    TuesdayMinutes = table.Column<int>(type: "integer", nullable: false),
                    WednesdayMinutes = table.Column<int>(type: "integer", nullable: false),
                    ThursdayMinutes = table.Column<int>(type: "integer", nullable: false),
                    FridayMinutes = table.Column<int>(type: "integer", nullable: false),
                    SaturdayMinutes = table.Column<int>(type: "integer", nullable: false),
                    SundayMinutes = table.Column<int>(type: "integer", nullable: false),
                    UpdatedByParentId = table.Column<Guid>(type: "uuid", nullable: true),
                    UpdatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_DeviceDailyLimits", x => x.DeviceId);
                    table.ForeignKey(
                        name: "FK_DeviceDailyLimits_Devices_DeviceId",
                        column: x => x.DeviceId,
                        principalTable: "Devices",
                        principalColumn: "Id",
                        onDelete: ReferentialAction.Cascade);
                });

            migrationBuilder.CreateIndex(
                name: "IX_DeviceDailyLimits_FamilyId",
                table: "DeviceDailyLimits",
                column: "FamilyId");

            migrationBuilder.CreateIndex(
                name: "IX_DeviceDailyLimits_FamilyId_ChildId",
                table: "DeviceDailyLimits",
                columns: new[] { "FamilyId", "ChildId" });
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropTable(
                name: "DeviceDailyLimits");

            migrationBuilder.DropColumn(
                name: "UsesOwnDailyLimit",
                table: "Devices");
        }
    }
}
