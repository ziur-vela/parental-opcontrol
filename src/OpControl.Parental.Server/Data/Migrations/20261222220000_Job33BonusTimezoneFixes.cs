using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace OpControl.Parental.Server.Data.Migrations
{
    /// <inheritdoc />
    public partial class Job33BonusTimezoneFixes : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<DateTime>(
                name: "DeviceLockSuspendedUntilUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.AddColumn<int>(
                name: "PinBonusMinutes",
                table: "Devices",
                type: "integer",
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "PinBonusStartUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "PinBonusUntilUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "PinUnlockStartUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "PinUnlockUntilUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.CreateTable(
                name: "ScheduleZoneRuntimeStates",
                columns: table => new
                {
                    Id = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    TimeZoneId = table.Column<string>(type: "character varying(80)", maxLength: 80, nullable: false),
                    ActiveScheduleId = table.Column<Guid>(type: "uuid", nullable: true),
                    ActiveScheduleName = table.Column<string>(type: "character varying(120)", maxLength: 120, nullable: true),
                    UpdatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_ScheduleZoneRuntimeStates", x => x.Id);
                });

            migrationBuilder.CreateIndex(
                name: "IX_ScheduleZoneRuntimeStates_ChildId_TimeZoneId",
                table: "ScheduleZoneRuntimeStates",
                columns: new[] { "ChildId", "TimeZoneId" },
                unique: true);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropTable(
                name: "ScheduleZoneRuntimeStates");

            migrationBuilder.DropColumn(
                name: "DeviceLockSuspendedUntilUtc",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "PinBonusMinutes",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "PinBonusStartUtc",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "PinBonusUntilUtc",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "PinUnlockStartUtc",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "PinUnlockUntilUtc",
                table: "Devices");
        }
    }
}
